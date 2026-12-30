package xyz.sirsnaryo.sirlogin.auth;

import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public final class AuthMeImport {
    private AuthMeImport() {
    }

    public static int[] run(File database, AccountStore store) throws SQLException {
        int imported = 0;
        int skipped = 0;
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT username, realname, password FROM authme")) {
            while (rows.next()) {
                String username = rows.getString("username");
                String realName = rows.getString("realname");
                String hash = rows.getString("password");
                if (username == null || hash == null || !hash.startsWith("$SHA$") || store.get(username) != null) {
                    skipped++;
                    continue;
                }
                String name = username.equalsIgnoreCase(realName) ? realName : username;
                store.put(new Account(name, hash, false, "", "", 0, "", ""));
                imported++;
            }
        }
        return new int[]{imported, skipped};
    }
}
