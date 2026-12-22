package com.bruno.economyexpand.storage;

import com.mongodb.MongoException;
import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.ReplaceOptions;
import org.bson.Document;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

public final class MongoWalletStorage implements WalletStorage {
    private final MongoClient client;
    private final MongoCollection<Document> wallets;

    public MongoWalletStorage(String uri, String database, String collection) {
        client = MongoClients.create(uri);
        MongoDatabase mongoDatabase = client.getDatabase(database);
        wallets = mongoDatabase.getCollection(collection);
    }

    private String key(UUID uuid, String currency) {
        return uuid.toString() + "|" + normalizeCurrency(currency);
    }

    @Override
    public synchronized BigDecimal read(UUID uuid, String currency, BigDecimal fallback) {
        Document document = wallets.find(new Document("_id", key(uuid, currency))).first();
        return readBalance(document, fallback);
    }

    private BigDecimal read(ClientSession session, UUID uuid, String currency, BigDecimal fallback) {
        Document document = wallets.find(session, new Document("_id", key(uuid, currency))).first();
        return readBalance(document, fallback);
    }

    private BigDecimal readBalance(Document document, BigDecimal fallback) {
        if (document == null) {
            return fallback;
        }
        try {
            return new BigDecimal(document.getString("balance"));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid wallet balance stored in MongoDB", exception);
        }
    }

    @Override
    public synchronized void write(UUID uuid, String currency, BigDecimal value) {
        replace(null, uuid, currency, value);
    }

    private void replace(ClientSession session, UUID uuid, String currency, BigDecimal value) {
        String walletKey = key(uuid, currency);
        Document document = new Document("_id", walletKey)
                .append("uuid", uuid.toString())
                .append("currency", normalizeCurrency(currency))
                .append("balance", value.toPlainString());
        ReplaceOptions options = new ReplaceOptions().upsert(true);

        if (session == null) {
            wallets.replaceOne(new Document("_id", walletKey), document, options);
        } else {
            wallets.replaceOne(session, new Document("_id", walletKey), document, options);
        }
    }

    /**
     * Uses a MongoDB multi-document transaction when the server supports it.
     * Standalone MongoDB servers fall back to the storage interface's rollback-aware
     * two-write implementation to preserve compatibility with existing deployments.
     */
    @Override
    public synchronized boolean transfer(UUID from, UUID to, String currency, BigDecimal amount,
                                          BigDecimal fromDefault, BigDecimal toDefault) {
        try (ClientSession session = client.startSession()) {
            session.startTransaction();
            try {
                BigDecimal source = read(session, from, currency, fromDefault);
                BigDecimal target = read(session, to, currency, toDefault);
                if (source.compareTo(amount) < 0) {
                    session.abortTransaction();
                    return false;
                }

                replace(session, from, currency, source.subtract(amount));
                replace(session, to, currency, target.add(amount));
                session.commitTransaction();
                return true;
            } catch (MongoException exception) {
                abortQuietly(session);
                if (transactionsUnsupported(exception)) {
                    return WalletStorage.super.transfer(
                            from, to, currency, amount, fromDefault, toDefault);
                }
                throw new IllegalStateException("MongoDB wallet transfer failed", exception);
            } catch (RuntimeException exception) {
                abortQuietly(session);
                throw exception;
            }
        } catch (MongoException exception) {
            if (transactionsUnsupported(exception)) {
                return WalletStorage.super.transfer(from, to, currency, amount, fromDefault, toDefault);
            }
            throw new IllegalStateException("MongoDB wallet transfer failed", exception);
        }
    }

    private static boolean transactionsUnsupported(MongoException exception) {
        String message = exception.getMessage() == null
                ? "" : exception.getMessage().toLowerCase(Locale.ROOT);
        return exception.getCode() == 20
                || message.contains("transaction numbers are only allowed on a replica set")
                || message.contains("transactions are not supported");
    }

    private static void abortQuietly(ClientSession session) {
        try {
            session.abortTransaction();
        } catch (RuntimeException ignored) {
        }
    }

    private static String normalizeCurrency(String currency) {
        return currency.toLowerCase(Locale.ROOT);
    }

    @Override
    public void close() {
        client.close();
    }
}
