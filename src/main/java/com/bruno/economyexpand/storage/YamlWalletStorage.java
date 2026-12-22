package com.bruno.economyexpand.storage;

import cn.nukkit.utils.Config;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

public final class YamlWalletStorage implements WalletStorage {
    private final Config data;

    public YamlWalletStorage(String file) {
        data = new Config(file, Config.YAML);
    }

    private String key(UUID uuid, String currency) {
        return uuid.toString() + "|" + currency.toLowerCase(Locale.ROOT);
    }

    @Override
    public synchronized BigDecimal read(UUID uuid, String currency, BigDecimal fallback) {
        Object value = data.get(key(uuid, currency));
        if (value == null) {
            return fallback;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid wallet balance stored in YAML", exception);
        }
    }

    @Override
    public synchronized void write(UUID uuid, String currency, BigDecimal value) {
        data.set(key(uuid, currency), value.toPlainString());
        data.save();
    }

    /**
     * Updates both wallet entries in memory and persists them with one file save.
     */
    @Override
    public synchronized boolean transfer(UUID from, UUID to, String currency, BigDecimal amount,
                                          BigDecimal fromDefault, BigDecimal toDefault) {
        BigDecimal source = read(from, currency, fromDefault);
        BigDecimal target = read(to, currency, toDefault);
        if (source.compareTo(amount) < 0) {
            return false;
        }

        String sourceKey = key(from, currency);
        String targetKey = key(to, currency);
        BigDecimal newSource = source.subtract(amount);
        BigDecimal newTarget = target.add(amount);

        try {
            data.set(sourceKey, newSource.toPlainString());
            data.set(targetKey, newTarget.toPlainString());
            data.save();
            return true;
        } catch (RuntimeException exception) {
            // Restore both values in memory and attempt to persist the rollback.
            data.set(sourceKey, source.toPlainString());
            data.set(targetKey, target.toPlainString());
            try {
                data.save();
            } catch (RuntimeException rollbackException) {
                exception.addSuppressed(rollbackException);
            }
            throw new IllegalStateException("YAML wallet transfer failed", exception);
        }
    }

    @Override
    public synchronized void close() {
        data.save();
    }
}
