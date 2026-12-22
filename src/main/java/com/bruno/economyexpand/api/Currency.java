package com.bruno.economyexpand.api;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Immutable configuration and formatting information for one secondary currency.
 */
public final class Currency {
    private final String id;
    private final String name;
    private final String symbol;
    private final String singular;
    private final String plural;
    private final int decimals;
    private final BigDecimal startingBalance;
    private final BigDecimal maxBalance;
    private final boolean enabled;

    public Currency(String id, String name, String symbol, String singular, String plural,
                    int decimals, BigDecimal startingBalance, BigDecimal maxBalance, boolean enabled) {
        this.id = id;
        this.name = name;
        this.symbol = symbol;
        this.singular = singular;
        this.plural = plural;
        this.decimals = decimals;
        this.startingBalance = startingBalance;
        this.maxBalance = maxBalance;
        this.enabled = enabled;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSymbol() {
        return symbol;
    }

    public String getSingular() {
        return singular;
    }

    public String getPlural() {
        return plural;
    }

    public int getDecimals() {
        return decimals;
    }

    public BigDecimal getStartingBalance() {
        return startingBalance;
    }

    public BigDecimal getMaxBalance() {
        return maxBalance;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public BigDecimal normalize(BigDecimal value) {
        return value.setScale(decimals, RoundingMode.DOWN);
    }

    public String format(BigDecimal value) {
        return normalize(value).toPlainString();
    }

    /**
     * Returns the configured singular form for exactly one unit; plural otherwise.
     */
    public String getUnitName(BigDecimal amount) {
        return amount != null && amount.compareTo(BigDecimal.ONE) == 0 ? singular : plural;
    }
}
