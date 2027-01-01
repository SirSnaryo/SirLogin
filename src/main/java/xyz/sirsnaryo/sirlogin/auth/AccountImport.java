package xyz.sirsnaryo.sirlogin.auth;

import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Reads AuthMe and nLogin tables. Existing SirLogin accounts are never overwritten. */
public final class AccountImport {
    private AccountImport() {
    }

    public static int[] authMe(File database, AccountStore store) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database)) {
            return read(connection, "authme", "username", "realname", "ip", null, store);
        }
    }

    public static int[] nLogin(File database, AccountStore store) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database)) {
            return nLogin(connection, store);
        }
    }

    public static int[] nLogin(Connection connection, AccountStore store) throws SQLException {
        return read(connection, "nlogin", "last_name", "last_name", "last_ip", "mojang_id", store);
    }

    private static int[] read(Connection connection, String table, String nameColumn, String realColumn,
                              String ipColumn, String mojangColumn, AccountStore store) throws SQLException {
        int imported = 0;
        int skipped = 0;
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM " + table)) {
            Set<String> columns = new HashSet<>();
            var meta = rows.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                columns.add(meta.getColumnName(i).toLowerCase(Locale.ROOT));
            }
            while (rows.next()) {
                String name = rows.getString(nameColumn);
                String real = columns.contains(realColumn) ? rows.getString(realColumn) : null;
                String hash = rows.getString("password");
                if (hash == null) hash = "";
                String mojang = mojangColumn != null && columns.contains(mojangColumn)
                        ? rows.getString(mojangColumn) : null;
                boolean premium = mojang != null && !mojang.isEmpty();
                String ip = columns.contains(ipColumn) ? rows.getString(ipColumn) : null;
                if (name == null || !name.matches("[A-Za-z0-9_]{1,16}") || store.get(name) != null
                        || !(PasswordHasher.supported(hash) || premium && hash.isEmpty())) {
                    skipped++;
                    continue;
                }
                if (name.equalsIgnoreCase(real)) name = real;
                store.put(new Account(name, hash, premium, "", ip == null ? "" : ip, 0, "", ""));
                imported++;
            }
        }
        return new int[]{imported, skipped};
    }
}
