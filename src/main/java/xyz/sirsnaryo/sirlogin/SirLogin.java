package xyz.sirsnaryo.sirlogin;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.command.AdminCommand;
import xyz.sirsnaryo.sirlogin.setup.SetupWizard;
import xyz.sirsnaryo.sirlogin.command.Commands;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.dialog.DialogScreens;
import xyz.sirsnaryo.sirlogin.listener.ConnectionListener;
import xyz.sirsnaryo.sirlogin.listener.ProtectionListener;
import xyz.sirsnaryo.sirlogin.platform.Tasks;
import xyz.sirsnaryo.sirlogin.premium.PremiumListener;
import xyz.sirsnaryo.sirlogin.security.InventoryHider;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.util.logging.Level;

public final class SirLogin extends JavaPlugin {
    private AccountStore store;
    private AuthService auth;
    private PremiumListener premium;
    private InventoryHider inventory;
    private Tasks tasks;

    @Override
    public void onEnable() {
        tasks = new Tasks(this);
        Settings settings = new Settings(this);
        try {
            settings.load();
            store = new AccountStore(this);
            store.load();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Cannot load files. Stopping the server so nobody joins unprotected.", e);
            Bukkit.shutdown();
            return;
        }
        auth = new AuthService(this, settings, store, tasks);
        Runnable applyPremium = () -> startPremium(settings);
        boolean paper = present("io.papermc.paper.dialog.Dialog");
        if (paper) startDialogs(settings);
        else getLogger().warning("Dialogs and premium UUIDs need Paper or Purpur. Using chat commands.");
        SetupWizard wizard = new SetupWizard(this, settings, auth, paper, applyPremium, tasks);
        auth.useSetup(wizard);
        AdminCommand admin = new AdminCommand(this, settings, store, auth, applyPremium, tasks);
        Commands commands = new Commands(settings, store, auth, wizard, admin);
        for (String name : new String[]{"login", "register", "changepassword", "logout",
                "unregister", "2fa", "recovery", "recover", "premium", "cracked"}) {
            getCommand(name).setExecutor(commands);
            getCommand(name).setTabCompleter(commands);
        }
        getCommand("loginadmin").setExecutor(admin);
        getCommand("loginadmin").setTabCompleter(admin);
        getServer().getPluginManager().registerEvents(wizard, this);
        getServer().getPluginManager().registerEvents(admin, this);
        getServer().getPluginManager().registerEvents(commands, this);
        getServer().getPluginManager().registerEvents(new ConnectionListener(settings, store, auth, paper), this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(settings, auth), this);
        getServer().getPluginManager().registerEvents(auth.hider(), this);
        if (getServer().getPluginManager().isPluginEnabled("packetevents")) startInventoryHider();
        startPremium(settings);
        auth.trust().warn(getLogger());
        Bukkit.getOnlinePlayers().forEach(player -> tasks.run(player, () -> auth.join(player)));
    }

    private static boolean present(String type) {
        try {
            Class.forName(type);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private void startDialogs(Settings settings) {
        DialogScreens dialogs = new DialogScreens(settings, store, auth, tasks);
        auth.useDialogs(dialogs);
        getServer().getPluginManager().registerEvents(dialogs, this);
    }

    private void startInventoryHider() {
        inventory = new InventoryHider(auth::isLocked);
        auth.hider().useInventoryHider(inventory::clear);
    }

    private void startPremium(Settings settings) {
        if (premium != null) premium.stop();
        premium = null;
        auth.premiumActive(false);
        if (!settings.config().getBoolean("premium.enabled", true)
                || settings.config().getBoolean("proxy.enabled")) return;
        if (Bukkit.getOnlineMode()) {
            getLogger().warning("online-mode=true, premium autologin is not needed and stays off.");
        } else if (!getServer().getPluginManager().isPluginEnabled("packetevents")) {
            getLogger().warning("PacketEvents not installed, premium autologin is off.");
        } else {
            premium = PremiumListener.start(this, settings, auth, store);
            auth.premiumActive(premium != null);
        }
    }

    @Override
    public void onDisable() {
        if (premium != null) premium.stop();
        if (auth != null) auth.shutdown();
        if (inventory != null) inventory.stop();
        inventory = null;
        if (store != null) store.shutdown();
        if (tasks != null) tasks.cancelAll();
        premium = null;
        auth = null;
        store = null;
    }
}
