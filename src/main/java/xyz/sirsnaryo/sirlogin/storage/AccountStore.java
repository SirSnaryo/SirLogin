package xyz.sirsnaryo.sirlogin.storage;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

public final class AccountStore {
    private final JavaPlugin plugin;
    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final ExecutorService database = Executors.newSingleThreadExecutor();
    private final Properties login = new Properties();
    private String url;
    private String table = "sirlogin_accounts";
    private Connection connection;

    public AccountStore(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() throws IOException, InvalidConfigurationException, SQLException {
        File file = new File(plugin.getDataFolder(), "database.yml");
        if (!file.exists()) plugin.saveResource("database.yml", false);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file);
        var old = yaml.getConfigurationSection("accounts");
        if (old != null) {
            Files.copy(file.toPath(), file.toPath().resolveSibling("database-old.yml"),
                    StandardCopyOption.REPLACE_EXISTING);
            Files.delete(file.toPath());
            plugin.saveResource("database.yml", false);
            yaml = new YamlConfiguration();
            yaml.load(file);
        }
        configure(yaml);
        try (Statement statement = connection().createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + table + " (name_key VARCHAR(32) PRIMARY KEY, "
                    + "name VARCHAR(32) NOT NULL, password VARCHAR(255) NOT NULL, premium SMALLINT NOT NULL, "
                    + "register_ip VARCHAR(45) NOT NULL, last_ip VARCHAR(45) NOT NULL, last_login BIGINT NOT NULL)");
            addColumn(statement, "totp", "VARCHAR(64)");
            addColumn(statement, "recovery", "VARCHAR(255)");
            try (ResultSet rows = statement.executeQuery("SELECT * FROM " + table)) {
                while (rows.next()) accounts.put(rows.getString("name_key"), read(rows));
            }
        }
        if (old == null) return;
        for (String key : old.getKeys(false)) {
            var a = old.getConfigurationSection(key);
            if (a == null || accounts.containsKey(key)) continue;
            put(new Account(a.getString("name", key), a.getString("password", ""), a.getBoolean("premium"),
                    a.getString("register-ip", ""), a.getString("last-ip", ""), a.getLong("last-login"), "", ""));
        }
        plugin.getLogger().info("Imported old accounts. The old file is database-old.yml.");
    }

    private void addColumn(Statement statement, String name, String type) throws SQLException {
        try (ResultSet columns = statement.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
            var meta = columns.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                if (meta.getColumnName(i).equalsIgnoreCase(name)) return;
            }
        }
        statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + name + " " + type + " NOT NULL DEFAULT ''");
    }

    private void configure(YamlConfiguration yaml) throws SQLException {
        String type = yaml.getString("type", "sqlite").toLowerCase(Locale.ROOT);
        if (type.equals("sqlite")) {
            url = "jdbc:sqlite:" + new File(plugin.getDataFolder(), yaml.getString("sqlite.file", "accounts.db"));
            return;
        }
        if (!type.equals("mysql") && !type.equals("mariadb")) throw new SQLException("Unknown database type: " + type);
        table = yaml.getString("mysql.table", table);
        if (!table.matches("[A-Za-z0-9_]{1,48}")) throw new SQLException("Invalid table name: " + table);
        url = "jdbc:mysql://" + yaml.getString("mysql.host", "localhost") + ":" + yaml.getInt("mysql.port", 3306)
                + "/" + yaml.getString("mysql.database", "sirlogin") + "?connectTimeout=5000&socketTimeout=10000"
                + (yaml.getBoolean("mysql.ssl") ? "&sslMode=REQUIRED" : "&sslMode=DISABLED&allowPublicKeyRetrieval=true");
        login.setProperty("user", yaml.getString("mysql.username", "root"));
        login.setProperty("password", yaml.getString("mysql.password", ""));
    }

    private Connection connection() throws SQLException {
        if (connection == null || !connection.isValid(2)) {
            if (connection != null) connection.close();
            connection = DriverManager.getConnection(url, login);
        }
        return connection;
    }

    private static Account read(ResultSet row) throws SQLException {
        return new Account(row.getString("name"), row.getString("password"), row.getInt("premium") == 1,
                row.getString("register_ip"), row.getString("last_ip"), row.getLong("last_login"),
                row.getString("totp"), row.getString("recovery"));
    }

    public boolean refresh(String name) {
        String key = key(name);
        try {
            database.submit(() -> {
                try (PreparedStatement query = connection().prepareStatement(
                        "SELECT * FROM " + table + " WHERE name_key = ?")) {
                    query.setString(1, key);
                    try (ResultSet row = query.executeQuery()) {
                        if (row.next()) accounts.put(key, read(row));
                        else accounts.remove(key);
                    }
                }
                return null;
            }).get(8, TimeUnit.SECONDS);
            return true;
        } catch (ExecutionException | TimeoutException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read account " + name, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    public Account get(String name) {
        return accounts.get(key(name));
    }

    public void put(Account a) {
        String key = key(a.name());
        accounts.put(key, a);
        database.execute(() -> update("REPLACE INTO " + table + " (name_key, name, password, premium, "
                        + "register_ip, last_ip, last_login, totp, recovery) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                key, a.name(), a.hash(), a.premium() ? 1 : 0, a.registerIp(), a.lastIp(), a.lastLogin(),
                a.totp(), a.recovery()));
    }

    public boolean remove(String name) {
        String key = key(name);
        if (accounts.remove(key) == null) return false;
        database.execute(() -> update("DELETE FROM " + table + " WHERE name_key = ?", key));
        return true;
    }

    /** An nLogin table in the same MySQL database as ours. Call off the main thread. */
    public int[] importNLoginTable() throws Exception {
        if (url.startsWith("jdbc:sqlite:")) throw new SQLException("database.yml is not set to MySQL");
        try (Connection source = DriverManager.getConnection(url, login)) {
            return xyz.sirsnaryo.sirlogin.auth.AccountImport.nLogin(source, this);
        }
    }

    public long countByRegisterIp(String ip) {
        return accounts.values().stream().filter(a -> !a.premium() && a.registerIp().equals(ip)).count();
    }

    public java.util.List<String> sharingIp(Account account) {
        return accounts.values().stream()
                .filter(a -> !account.lastIp().isEmpty() && account.lastIp().equals(a.lastIp())
                        || !account.registerIp().isEmpty() && account.registerIp().equals(a.registerIp()))
                .map(Account::name).sorted().toList();
    }

    private void update(String sql, Object... values) {
        try (PreparedStatement statement = connection().prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            statement.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Database write failed", e);
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public void shutdown() {
        database.shutdown();
        try {
            if (!database.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Database was still saving at shutdown.");
            }
            if (connection != null) connection.close();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "Could not close the database", e);
        }
    }
}
