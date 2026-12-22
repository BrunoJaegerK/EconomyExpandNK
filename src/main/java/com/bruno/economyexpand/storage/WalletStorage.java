package com.bruno.economyexpand.storage;

import java.math.BigDecimal;
import java.util.UUID;

public interface WalletStorage {
    BigDecimal read(UUID uuid, String currency, BigDecimal defaultValue);

    void write(UUID uuid, String currency, BigDecimal value);

    /**
     * Compatibility fallback for storage implementations without native transactions.
     * Implementations with transactional or batch-write support should override this.
     */
    default boolean transfer(UUID from, UUID to, String currency, BigDecimal amount,
                             BigDecimal fromDefault, BigDecimal toDefault) {
        synchronized (this) {
            BigDecimal source = read(from, currency, fromDefault);
            BigDecimal target = read(to, currency, toDefault);
            if (source.compareTo(amount) < 0) {
                return false;
            }

            try {
                write(from, currency, source.subtract(amount));
                write(to, currency, target.add(amount));
                return true;
            } catch (RuntimeException failure) {
                try {
                    write(from, currency, source);
                } catch (RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                try {
                    write(to, currency, target);
                } catch (RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw new IllegalStateException("Wallet transfer failed", failure);
            }
        }
    }

    void close();
}
