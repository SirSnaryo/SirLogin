package xyz.sirsnaryo.sirlogin.command;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.platform.Tasks;
import xyz.sirsnaryo.sirlogin.auth.AccountImport;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.io.File;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public final class AdminCommand implements TabExecutor, Listener {
    private static final List<String> ACTIONS = List.of("reload", "forcelogin", "forcelogout", "changepassword",
            "register", "unregister", "info", "setspawn", "delspawn", "import",
            "alts", "unlock", "cracked");

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final Runnable afterReload;
    private final Tasks tasks;

    public AdminCommand(JavaPlugin plugin, Settings settings, AccountStore store, AuthService auth,
                        Runnable afterReload, Tasks tasks) {
        this.tasks = tasks;
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.auth = auth;
        this.afterReload = afterReload;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        run(sender, args);
        return true;
    }

    void run(CommandSender sender, String[] args) {
        if (args.length == 0 || sender instanceof Player player && auth.isLocked(player)) return;
        String action = args[0].toLowerCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) return;
        if (!sender.hasPermission("sirlogin.admin." + action)) {
            settings.send(sender, "no-permission");
            return;
        }
        int expected = switch (action) {
            case "reload", "setspawn", "delspawn" -> 1;
            case "changepassword", "register" -> 3;
            default -> 2;
        };
        boolean mysqlImport = action.equals("import") && args.length == 3 && args[2].equalsIgnoreCase("mysql");
        if (args.length != expected && !mysqlImport) return;
        switch (action) {
            case "reload" -> reload(sender);
            case "setspawn" -> setSpawn(sender);
            case "delspawn" -> saveSpawn(sender, null, "spawn-removed");
            case "changepassword" -> auth.adminPassword(sender, args[1], args[2], false);
            case "register" -> auth.adminPassword(sender, args[1], args[2], true);
            case "unregister" -> unregister(sender, args[1]);
            case "import" -> importAccounts(sender, args[1], mysqlImport);
            case "cracked" -> auth.adminCracked(sender, args[1]);
            case "info" -> info(sender, args[1]);
            case "alts" -> alts(sender, args[1]);
            case "unlock" -> settings.send(sender, auth.guard().clear(args[1]) ? "admin-done" : "not-locked");
            default -> {
                Player target = plugin.getServer().getPlayerExact(args[1]);
                if (target == null) settings.send(sender, "unknown-account");
                else if (action.equals("forcelogin")) auth.forceLogin(sender, target);
                else auth.forceLogout(sender, target);
            }
        }
    }

    private void importAccounts(CommandSender sender, String source, boolean mysql) {
        boolean nlogin = source.equalsIgnoreCase("nlogin");
        if (!nlogin && (!source.equalsIgnoreCase("authme") || mysql)) return;
        File database = new File(plugin.getDataFolder().getParentFile(),
                nlogin ? "nLogin/nlogin.db" : "AuthMe/authme.db");
        if (!mysql && !database.isFile()) {
            settings.send(sender, "import-missing");
            return;
        }
        tasks.async(() -> {
            try {
                int[] result = mysql ? store.importNLoginTable()
                        : nlogin ? AccountImport.nLogin(database, store) : AccountImport.authMe(database, store);
                plugin.getLogger().info("Import: " + result[0] + " imported, " + result[1] + " skipped");
                tasks.global(() -> sender.sendMessage(settings.text("import-done")
                        .replace("%imported%", String.valueOf(result[0]))
                        .replace("%skipped%", String.valueOf(result[1]))));
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Import failed", e);
                tasks.global(() -> settings.send(sender, "import-failed"));
            }
        });
    }

    private void reload(CommandSender sender) {
        try {
            settings.load();
            afterReload.run();
            settings.send(sender, "reloaded");
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Reload failed, old settings kept", e);
            sender.sendMessage("Reload failed, see console.");
        }
    }

    private void setSpawn(CommandSender sender) {
        if (sender instanceof Player player) saveSpawn(sender, player.getLocation(), "spawn-set");
    }

    private void saveSpawn(CommandSender sender, Location location, String message) {
        try {
            settings.load();
            var config = settings.config();
            config.set("join-location.spawn", null);
            if (location != null) {
                config.set("join-location.spawn.world", location.getWorld().getName());
                config.set("join-location.spawn.x", location.getX());
                config.set("join-location.spawn.y", location.getY());
                config.set("join-location.spawn.z", location.getZ());
                config.set("join-location.spawn.yaw", location.getYaw());
                config.set("join-location.spawn.pitch", location.getPitch());
            }
            settings.save();
            settings.send(sender, message);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save the login spawn", e);
        }
    }

    private void unregister(CommandSender sender, String name) {
        if (!store.remove(name)) {
            settings.send(sender, "unknown-account");
            return;
        }
        settings.send(sender, "unregistered");
        Player target = plugin.getServer().getPlayerExact(name);
        if (target != null) tasks.run(target, () -> target.kickPlayer(settings.text("unregistered")));
    }

    private void info(CommandSender sender, String name) {
        Account account = store.get(name);
        if (account == null) {
            settings.send(sender, "unknown-account");
            return;
        }
        sender.sendMessage(settings.text("admin-info")
                .replace("%name%", account.name())
                .replace("%premium%", account.premium() ? "yes" : "no")
                .replace("%online%", plugin.getServer().getPlayerExact(account.name()) != null ? "yes" : "no")
                .replace("%ip%", account.lastIp().isEmpty() ? "-" : account.lastIp())
                .replace("%date%", account.lastLogin() == 0 ? "-" : Instant.ofEpochMilli(account.lastLogin()).toString()));
    }

    private void alts(CommandSender sender, String name) {
        Account account = store.get(name);
        if (account == null) {
            settings.send(sender, "unknown-account");
            return;
        }
        sender.sendMessage(settings.text("admin-alts")
                .replace("%name%", account.name())
                .replace("%accounts%", String.join(", ", store.sharingIp(account))));
    }

    @EventHandler
    public void onCommandList(PlayerCommandSendEvent event) {
        if (ACTIONS.stream().noneMatch(a -> event.getPlayer().hasPermission("sirlogin.admin." + a))) {
            event.getCommands().removeIf(c -> c.endsWith("loginadmin") || c.endsWith("sirlogin"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String start = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            return ACTIONS.stream().filter(a -> a.startsWith(start) && sender.hasPermission("sirlogin.admin." + a))
                    .toList();
        }
        if (args.length == 2 && ACTIONS.stream().anyMatch(a -> sender.hasPermission("sirlogin.admin." + a))) {
            return plugin.getServer().getOnlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(start)).toList();
        }
        return List.of();
    }
}
