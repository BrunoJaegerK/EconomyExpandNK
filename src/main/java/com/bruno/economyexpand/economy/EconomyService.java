package com.bruno.economyexpand.economy;

import com.bruno.economyexpand.EconomyExpandNK;
import com.bruno.economyexpand.api.Currency;
import com.bruno.economyexpand.api.SecondaryEconomy;
import com.bruno.economyexpand.storage.WalletStorage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

/**
 * Owns balance validation and serializes wallet operations within this server instance.
 */
public final class EconomyService implements SecondaryEconomy {
    private final EconomyExpandNK plugin;
    private final WalletStorage storage;

    public EconomyService(EconomyExpandNK plugin, WalletStorage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    @Override
    public Currency getCurrency(String id) {
        return plugin.currency(id);
    }

    @Override
    public Collection<Currency> getCurrencies() {
        return Collections.unmodifiableCollection(plugin.currenciesView());
    }

    @Override
    public synchronized BigDecimal getBalance(UUID player, String currencyId) {
        requirePlayer(player);
        Currency currency = requireCurrency(currencyId);
        BigDecimal balance = storage.read(player, currency.getId(), currency.getStartingBalance());
        if (balance == null) {
            throw new IllegalStateException("Storage returned a null wallet balance");
        }
        return balance.setScale(currency.getDecimals(), RoundingMode.DOWN);
    }

    @Override
    public synchronized boolean deposit(UUID player, String currencyId, BigDecimal amount) {
        requirePlayer(player);
        if (!isPositive(amount)) {
            return false;
        }

        Currency currency = requireCurrency(currencyId);
        BigDecimal normalized = currency.normalize(amount);
        if (normalized.signum() <= 0) {
            return false;
        }

        BigDecimal updated = getBalance(player, currencyId).add(normalized);
        if (updated.compareTo(currency.getMaxBalance()) > 0) {
            return false;
        }

        storage.write(player, currency.getId(), updated);
        return true;
    }

    @Override
    public synchronized boolean withdraw(UUID player, String currencyId, BigDecimal amount) {
        requirePlayer(player);
        if (!isPositive(amount)) {
            return false;
        }

        Currency currency = requireCurrency(currencyId);
        BigDecimal normalized = currency.normalize(amount);
        if (normalized.signum() <= 0) {
            return false;
        }

        BigDecimal updated = getBalance(player, currencyId).subtract(normalized);
        if (updated.signum() < 0) {
            return false;
        }

        storage.write(player, currency.getId(), updated);
        return true;
    }

    @Override
    public synchronized boolean setBalance(UUID player, String currencyId, BigDecimal amount) {
        requirePlayer(player);
        if (amount == null || amount.signum() < 0) {
            return false;
        }

        Currency currency = requireCurrency(currencyId);
        BigDecimal normalized = currency.normalize(amount);
        if (normalized.compareTo(currency.getMaxBalance()) > 0) {
            return false;
        }

        storage.write(player, currency.getId(), normalized);
        return true;
    }

    @Override
    public synchronized boolean transfer(UUID from, UUID to, String currencyId, BigDecimal amount) {
        requirePlayer(from);
        requirePlayer(to);
        if (from.equals(to) || !isPositive(amount)) {
            return false;
        }

        Currency currency = requireCurrency(currencyId);
        BigDecimal normalized = currency.normalize(amount);
        if (normalized.signum() <= 0) {
            return false;
        }

        BigDecimal sourceBalance = getBalance(from, currencyId);
        BigDecimal targetBalance = getBalance(to, currencyId);
        if (sourceBalance.compareTo(normalized) < 0
                || targetBalance.add(normalized).compareTo(currency.getMaxBalance()) > 0) {
            return false;
        }

        return storage.transfer(from, to, currency.getId(), normalized,
                currency.getStartingBalance(), currency.getStartingBalance());
    }

    private Currency requireCurrency(String id) {
        Currency currency = plugin.currency(id);
        if (currency == null || !currency.isEnabled()) {
            throw new IllegalArgumentException("Currency not found or disabled: " + id);
        }
        return currency;
    }

    private static boolean isPositive(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    private static void requirePlayer(UUID player) {
        if (player == null) {
            throw new IllegalArgumentException("Player UUID cannot be null");
        }
    }
}
