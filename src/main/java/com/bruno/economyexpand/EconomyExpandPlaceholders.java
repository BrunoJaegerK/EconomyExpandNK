package com.bruno.economyexpand;

import cn.nukkit.Player;
import com.bruno.economyexpand.api.Currency;
import com.creeperface.nukkit.placeholderapi.api.PlaceholderAPI;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Registers stable placeholders once. Loaders read current plugin state, so reloads
 * do not require duplicate registrations or stale captured currency values.
 */
public final class EconomyExpandPlaceholders {
    private final EconomyExpandNK plugin;

    public EconomyExpandPlaceholders(EconomyExpandNK plugin) {
        this.plugin = plugin;
    }

    public void register() {
        PlaceholderAPI api = PlaceholderAPI.getInstance();
        if (api == null) {
            plugin.getLogger().warning("PlaceholderAPI está instalado, pero su API todavía no está disponible.");
            return;
        }

        registerVisitor(api, "economyexpand_balance",
                player -> balance(player, plugin.defaultCurrency()));
        registerStatic(api, "economyexpand_total_currencies",
                () -> String.valueOf(plugin.getEnabledCurrencyCount()));

        Map<String, String> suffixOwners = new HashMap<>();
        for (Currency currency : plugin.getEconomy().getCurrencies()) {
            if (!currency.isEnabled()) {
                continue;
            }

            final String currencyId = currency.getId().toLowerCase(Locale.ROOT);
            final String suffix = currencyId.replaceAll("[^a-z0-9_]", "_");
            String previousId = suffixOwners.putIfAbsent(suffix, currencyId);
            if (previousId != null && !previousId.equals(currencyId)) {
                plugin.getLogger().warning("No se registraron placeholders para '" + currencyId
                        + "': su ID genera el mismo sufijo que '" + previousId + "'.");
                continue;
            }

            registerVisitor(api, "economyexpand_balance_" + suffix,
                    player -> balance(player, currencyId));
            registerVisitor(api, "economyexpand_balance_formatted_" + suffix,
                    player -> formattedBalance(player, currencyId));
            registerStatic(api, "economyexpand_symbol_" + suffix,
                    () -> currencyValue(currencyId, true));
            registerStatic(api, "economyexpand_name_" + suffix,
                    () -> currencyValue(currencyId, false));
        }

        plugin.getLogger().info("Placeholders de PlaceholderAPI comprobados para "
                + plugin.getEnabledCurrencyCount() + " monedas.");
    }

    private void registerVisitor(PlaceholderAPI api, String name, Function<Player, String> loader) {
        if (!canRegister(api, name)) {
            return;
        }
        try {
            api.builder(name, String.class)
                    .visitorLoader(entry -> loader.apply(entry.getPlayer()))
                    .build();
        } catch (Throwable error) {
            plugin.getLogger().error("No se pudo registrar el placeholder " + name, error);
        }
    }

    private void registerStatic(PlaceholderAPI api, String name, Supplier<String> loader) {
        if (!canRegister(api, name)) {
            return;
        }
        try {
            api.builder(name, String.class)
                    .loader(entry -> loader.get())
                    .build();
        } catch (Throwable error) {
            plugin.getLogger().error("No se pudo registrar el placeholder " + name, error);
        }
    }

    private boolean canRegister(PlaceholderAPI api, String name) {
        if (api.getPlaceholder(name) != null) {
            // PlaceholderAPI has no public unregister/replace operation.
            return false;
        }
        return true;
    }

    private String balance(Player player, String currencyId) {
        if (player == null || plugin.getEconomy() == null) {
            return "0";
        }

        Currency currency = plugin.getEconomy().getCurrency(currencyId);
        if (currency == null || !currency.isEnabled()) {
            return "0";
        }

        try {
            BigDecimal amount = plugin.getEconomy().getBalance(player.getUniqueId(), currencyId);
            return currency.format(amount);
        } catch (RuntimeException exception) {
            plugin.getLogger().error("No se pudo obtener el saldo de " + player.getName()
                    + " para la moneda " + currencyId, exception);
            return "0";
        }
    }

    private String formattedBalance(Player player, String currencyId) {
        Currency currency = plugin.getEconomy() == null
                ? null : plugin.getEconomy().getCurrency(currencyId);
        return currency == null || !currency.isEnabled()
                ? "0" : currency.getSymbol() + balance(player, currencyId);
    }

    private String currencyValue(String currencyId, boolean symbol) {
        Currency currency = plugin.getEconomy() == null
                ? null : plugin.getEconomy().getCurrency(currencyId);
        if (currency == null || !currency.isEnabled()) {
            return "";
        }
        return symbol ? currency.getSymbol() : currency.getName();
    }
}
