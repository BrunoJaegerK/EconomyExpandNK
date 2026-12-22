package com.bruno.economyexpand;

import cn.nukkit.plugin.PluginBase;
import cn.nukkit.utils.Config;
import cn.nukkit.utils.ConfigSection;
import com.bruno.economyexpand.api.Currency;
import com.bruno.economyexpand.api.SecondaryEconomy;
import com.bruno.economyexpand.economy.EconomyService;
import com.bruno.economyexpand.storage.MongoWalletStorage;
import com.bruno.economyexpand.storage.SqlWalletStorage;
import com.bruno.economyexpand.storage.WalletStorage;
import com.bruno.economyexpand.storage.YamlWalletStorage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class EconomyExpandNK extends PluginBase {
    private static EconomyExpandNK instance;

    private final Map<String, Currency> currencies = new LinkedHashMap<>();
    private WalletStorage storage;
    private SecondaryEconomy economy;
    private Config messages;
    private String activeStorageConfiguration;

    public static EconomyExpandNK getInstance() {
        return instance;
    }

    public SecondaryEconomy getEconomy() {
        return economy;
    }

    public Currency currency(String id) {
        return id == null ? null : currencies.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<Currency> currenciesView() {
        return Collections.unmodifiableCollection(currencies.values());
    }

    public int getEnabledCurrencyCount() {
        int count = 0;
        for (Currency currency : currencies.values()) {
            if (currency.isEnabled()) {
                count++;
            }
        }
        return count;
    }

    public String defaultCurrency() {
        String preferred = getConfig().getString("default-currency", "crystals");
        Currency configured = currency(preferred);
        if (configured != null && configured.isEnabled()) {
            return configured.getId();
        }

        for (Currency currency : currencies.values()) {
            if (currency.isEnabled()) {
                return currency.getId();
            }
        }
        return preferred == null ? "crystals" : preferred.toLowerCase(Locale.ROOT);
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        saveResource("currencies.yml", false);
        saveResource("messages.yml", false);
        reloadFiles();

        try {
            storage = createStorage();
            activeStorageConfiguration = storageConfigurationSignature();
        } catch (Exception exception) {
            getLogger().error("No se pudo inicializar el almacenamiento", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        economy = new EconomyService(this, storage);
        getServer().getCommandMap().register("economyexpand", new EconomyCommand(this));
        refreshPlaceholders();

        getLogger().info("EconomyExpandNK habilitado (" + getEnabledCurrencyCount()
                + " monedas, storage=" + getConfig().getSection("storage").getString("type", "h2") + ")");
    }

    private WalletStorage createStorage() throws Exception {
        ConfigSection storageConfig = getConfig().getSection("storage");
        String type = storageConfig.getString("type", "h2").toLowerCase(Locale.ROOT);
        ConfigSection sqlConfig = storageConfig.getSection("sql");
        ConfigSection mysqlConfig = sqlConfig.getSection("mysql");
        ConfigSection mongoConfig = storageConfig.getSection("mongodb");

        switch (type) {
            case "yaml":
                return new YamlWalletStorage(getDataFolder() + "/wallets.yml");
            case "sqlite":
                return new SqlWalletStorage("jdbc:sqlite:" + getDataFolder() + "/"
                        + sqlConfig.getString("sqlite-file", "wallets.db"), null, null);
            case "h2":
                return new SqlWalletStorage("jdbc:h2:file:" + getDataFolder() + "/"
                        + sqlConfig.getString("h2-file", "wallets-h2"), null, null);
            case "mysql": {
                String host = mysqlConfig.getString("host", "127.0.0.1");
                int port = mysqlConfig.getInt("port", 3306);
                String database = mysqlConfig.getString("database", "economyexpand");
                String username = mysqlConfig.getString("username", "root");
                String password = mysqlConfig.getString("password", "");
                boolean ssl = mysqlConfig.getBoolean("use-ssl", false);
                String url = "jdbc:mysql://" + host + ":" + port + "/" + database
                        + "?useSSL=" + ssl + "&serverTimezone=UTC";
                return new SqlWalletStorage(url, username, password);
            }
            case "mongodb":
                return new MongoWalletStorage(
                        mongoConfig.getString("uri", "mongodb://127.0.0.1:27017"),
                        mongoConfig.getString("database", "economyexpand"),
                        mongoConfig.getString("collection", "wallets"));
            default:
                throw new IllegalArgumentException("Unknown storage provider: " + type);
        }
    }

    /**
     * Reloads settings, currencies and messages. Storage connections are intentionally
     * kept alive; changing storage settings therefore requires a server restart.
     *
     * @return true when the storage configuration differs from the active connection.
     */
    public boolean reloadFiles() {
        reloadConfig();
        currencies.clear();

        Config currencyConfig = new Config(
                getDataFolder() + "/currencies.yml", Config.YAML);
        Object configuredCurrencies = currencyConfig.get("currencies");
        if (configuredCurrencies instanceof Map) {
            loadCurrencies((Map<?, ?>) configuredCurrencies);
        }

        messages = new Config(getDataFolder() + "/messages.yml", Config.YAML);

        boolean restartRequired = storage != null
                && activeStorageConfiguration != null
                && !activeStorageConfiguration.equals(storageConfigurationSignature());

        if (restartRequired) {
            getLogger().warning("La configuración de almacenamiento cambió. Reinicia el servidor para aplicar esos cambios.");
        }

        if (economy != null) {
            refreshPlaceholders();
        }
        return restartRequired;
    }

    private void loadCurrencies(Map<?, ?> configuredCurrencies) {
        for (Map.Entry<?, ?> entry : configuredCurrencies.entrySet()) {
            if (entry.getKey() == null || !(entry.getValue() instanceof Map)) {
                getLogger().warning("Se omitió una entrada de moneda con formato inválido.");
                continue;
            }

            String id = String.valueOf(entry.getKey()).trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty() || id.length() > 64) {
                getLogger().warning("Se omitió una moneda con ID vacío o superior a 64 caracteres: " + id);
                continue;
            }
            if (currencies.containsKey(id)) {
                getLogger().warning("ID de moneda duplicado después de normalizar mayúsculas: " + id);
                continue;
            }

            Map<?, ?> values = (Map<?, ?>) entry.getValue();
            Object configuredDecimalsValue = values.get("decimals");
            int configuredDecimals = configuredDecimalsValue == null ? 0 : integer(configuredDecimalsValue, -1);
            int decimals = Math.max(0, Math.min(8, configuredDecimals));
            if (configuredDecimalsValue != null && configuredDecimals != decimals) {
                getLogger().warning("La precisión de '" + id + "' debe estar entre 0 y 8. Se usará " + decimals + ".");
            }

            BigDecimal startingBalance = decimal(values.get("starting-balance"), BigDecimal.ZERO, id, "starting-balance")
                    .setScale(decimals, RoundingMode.DOWN);
            BigDecimal maxBalance = decimal(values.get("max-balance"), new BigDecimal("999999999"), id, "max-balance")
                    .setScale(decimals, RoundingMode.DOWN);

            if (startingBalance.signum() < 0 || maxBalance.signum() < 0
                    || startingBalance.compareTo(maxBalance) > 0) {
                getLogger().warning("Se omitió la moneda '" + id
                        + "': starting-balance y max-balance deben ser no negativos y el saldo inicial no puede superar el máximo.");
                continue;
            }

            Currency currency = new Currency(
                    id,
                    string(values.get("name"), id),
                    string(values.get("symbol"), ""),
                    string(values.get("singular"), id),
                    string(values.get("plural"), id),
                    decimals,
                    startingBalance,
                    maxBalance,
                    bool(values.get("enabled"), true));
            currencies.put(id, currency);
        }
    }

    private void refreshPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }

        try {
            new EconomyExpandPlaceholders(this).register();
        } catch (Throwable error) {
            getLogger().error("No se pudieron registrar los placeholders de PlaceholderAPI", error);
        }
    }

    private String storageConfigurationSignature() {
        return String.valueOf(getConfig().getSection("storage"));
    }

    public String message(String key) {
        return messages.getString(key, "§cMissing message: " + key);
    }

    public String render(String key, Map<String, String> values) {
        String result = message(key);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return message("prefix") + result;
    }

    private static String string(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    private static int integer(Object value, int fallback) {
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static boolean bool(Object value, boolean fallback) {
        return value == null ? fallback : Boolean.parseBoolean(String.valueOf(value));
    }

    private BigDecimal decimal(Object value, BigDecimal fallback, String currencyId, String field) {
        if (value == null) {
            return fallback;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (Exception ignored) {
            getLogger().warning("Invalid " + field + " for currency '" + currencyId + "'. Using " + fallback + ".");
            return fallback;
        }
    }

    @Override
    public void onDisable() {
        if (storage != null) {
            storage.close();
            storage = null;
        }
        economy = null;
        instance = null;
    }
}
