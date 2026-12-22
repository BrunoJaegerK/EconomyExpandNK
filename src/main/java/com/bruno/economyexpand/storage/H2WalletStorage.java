package com.bruno.economyexpand.storage;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;

/**
 * Local H2 persistence for all EconomyExpandNK wallets.
 * The database file remains inside the plugin data directory.
 */
public final class H2WalletStorage implements WalletStorage {
    private final Connection connection;

    public H2WalletStorage(String databasePath) throws SQLException {
        try {
            Class.forName("com.bruno.economyexpand.libs.h2.Driver", true, getClass().getClassLoader());
        } catch (ClassNotFoundException exception) {
            throw new SQLException("No se encontró el controlador H2 integrado en EconomyExpandNK.", exception);
        }

        connection = DriverManager.getConnection("jdbc:h2:file:" + databasePath);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS economyexpand_wallets ("
                    + "player_uuid VARCHAR(36) NOT NULL, "
                    + "currency VARCHAR(64) NOT NULL, "
                    + "balance VARCHAR(64) NOT NULL, "
                    + "PRIMARY KEY(player_uuid,currency))");
        }
    }

    @Override
    public synchronized BigDecimal read(UUID uuid, String currency, BigDecimal fallback) {
        String sql = "SELECT balance FROM economyexpand_wallets WHERE player_uuid=? AND currency=?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, uuid.toString());
            statement.setString(2, normalizeCurrency(currency));
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? new BigDecimal(result.getString(1)) : fallback;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Wallet read failed", exception);
        }
    }

    @Override
    public synchronized void write(UUID uuid, String currency, BigDecimal value) {
        boolean previousAutoCommit = true;
        try {
            previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            upsert(uuid, currency, value);
            connection.commit();
        } catch (SQLException exception) {
            rollbackQuietly();
            throw new IllegalStateException("Wallet write failed", exception);
        } finally {
            restoreAutoCommit(previousAutoCommit);
        }
    }

    @Override
    public synchronized boolean transfer(UUID from, UUID to, String currency, BigDecimal amount,
                                          BigDecimal fromDefault, BigDecimal toDefault) {
        boolean previousAutoCommit = true;
        try {
            previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);

            BigDecimal source = read(from, currency, fromDefault);
            BigDecimal target = read(to, currency, toDefault);
            if (source.compareTo(amount) < 0) {
                connection.rollback();
                return false;
            }

            upsert(from, currency, source.subtract(amount));
            upsert(to, currency, target.add(amount));
            connection.commit();
            return true;
        } catch (SQLException exception) {
            rollbackQuietly();
            throw new IllegalStateException("Wallet transfer failed", exception);
        } catch (RuntimeException exception) {
            rollbackQuietly();
            throw exception;
        } finally {
            restoreAutoCommit(previousAutoCommit);
        }
    }

    private void upsert(UUID uuid, String currency, BigDecimal value) throws SQLException {
        String normalizedCurrency = normalizeCurrency(currency);
        boolean exists;

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT 1 FROM economyexpand_wallets WHERE player_uuid=? AND currency=?")) {
            query.setString(1, uuid.toString());
            query.setString(2, normalizedCurrency);
            try (ResultSet result = query.executeQuery()) {
                exists = result.next();
            }
        }

        if (exists) {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE economyexpand_wallets SET balance=? WHERE player_uuid=? AND currency=?")) {
                update.setString(1, value.toPlainString());
                update.setString(2, uuid.toString());
                update.setString(3, normalizedCurrency);
                update.executeUpdate();
            }
        } else {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO economyexpand_wallets(player_uuid,currency,balance) VALUES(?,?,?)")) {
                insert.setString(1, uuid.toString());
                insert.setString(2, normalizedCurrency);
                insert.setString(3, value.toPlainString());
                insert.executeUpdate();
            }
        }
    }

    private static String normalizeCurrency(String currency) {
        return currency.toLowerCase(Locale.ROOT);
    }

    private void rollbackQuietly() {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
        }
    }

    private void restoreAutoCommit(boolean previousAutoCommit) {
        try {
            connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
        }
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
        }
    }
}
