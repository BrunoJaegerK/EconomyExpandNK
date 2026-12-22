package com.bruno.economyexpand.storage;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Internal persistence contract. EconomyExpandNK currently ships only H2 storage.
 */
public interface WalletStorage {
    BigDecimal read(UUID uuid, String currency, BigDecimal defaultValue);

    void write(UUID uuid, String currency, BigDecimal value);

    boolean transfer(UUID from, UUID to, String currency, BigDecimal amount,
                     BigDecimal fromDefault, BigDecimal toDefault);

    void close();
}
