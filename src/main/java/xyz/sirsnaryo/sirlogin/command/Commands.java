package xyz.sirsnaryo.sirlogin.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.setup.SetupWizard;
import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class Commands implements TabExecutor, Listener {
    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final SetupWizard wizard;
    private final AdminCommand admin;

    public Commands(Settings settings, AccountStore store, AuthService auth, SetupWizard wizard, AdminCommand admin) {
        this.settings = settings;
        this.store = store;
        this.auth = auth;
        this.wizard = wizard;
        this.admin = admin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreprocess(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().substring(1).trim().split("\\s+");
        String label = parts[0].toLowerCase(Locale.ROOT).replaceFirst("^sirlogin:", "");
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        Player player = event.getPlayer();
        switch (label) {
            case "login", "l" -> password(player, "login", args);
            case "register", "reg" -> password(player, "register", args);
            case "changepassword" -> password(player, "changepassword", args);
            case "loginadmin", "sirlogin" -> {
                if (auth.inSetup(player)) {
                    if (args.length == 3 && args[0].equals("setup")) wizard.choose(player, args[1], args[2]);
                } else if (auth.isLocked(player)) {
                    settings.send(player, "must-login");
                } else {
                    admin.run(player, args);
                }
            }
            default -> {
                if (!auth.isLocked(player)
                        || settings.config().getStringList("login.allowed-commands").stream()
                        .anyMatch(label::equalsIgnoreCase)) {
                    return;
                }
                settings.send(player, "must-login");
            }
        }
        event.setCancelled(true);
    }

    private void password(Player player, String command, String[] args) {
        if (auth.inSetup(player)) return;
        if (!player.hasPermission("sirlogin." + command)) {
            settings.send(player, "no-permission");
            return;
        }
        if (args.length != (command.equals("login") ? 1 : 2)) return;
        Account account = store.get(player.getName());
        if (command.equals("changepassword")) {
            if (auth.isLocked(player)) settings.send(player, "must-login");
            else if (account != null && account.premium()) settings.send(player, "premium-no-password");
            else auth.changePassword(player, args[0], args[1]);
        } else if (!auth.isLocked(player)) {
            settings.send(player, "already-logged-in");
        } else if (command.equals("login")) {
            auth.login(player, args[0]);
        } else {
            auth.register(player, args[0], args[1]);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;
        if (!command.getName().equals("logout")) {
            password(player, command.getName(), args);
            return true;
        }
        if (auth.isLocked(player)) return true;
        Account account = store.get(player.getName());
        if (account == null || account.premium()) {
            settings.send(player, account == null ? "not-registered" : "premium-no-password");
            return true;
        }
        store.put(account.withoutSession());
        settings.send(player, "logout");
        auth.lock(player, false);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
