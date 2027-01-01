package xyz.sirsnaryo.sirlogin.security;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import xyz.sirsnaryo.sirlogin.config.Settings;

import java.io.File;
import java.util.List;
import java.util.logging.Logger;

/** Decides whether a forwarded premium UUID may skip the password. */
public final class ProxyTrust {
    private final Settings settings;

    public ProxyTrust(Settings settings) {
        this.settings = settings;
    }

    private static boolean velocityForwarding() {
        File file = new File("config/paper-global.yml");
        if (!file.isFile()) return false;
        YamlConfiguration paper = YamlConfiguration.loadConfiguration(file);
        String env = System.getenv("PAPER_VELOCITY_SECRET");
        return paper.getBoolean("proxies.velocity.enabled")
                && (!paper.getString("proxies.velocity.secret", "").isEmpty() || env != null && !env.isEmpty());
    }

    private List<String> allowed() {
        return settings.config().getStringList("proxy.allowed-addresses");
    }

    public boolean secure() {
        return settings.config().getBoolean("proxy.trust-forwarding") || !allowed().isEmpty()
                || velocityForwarding();
    }

    /** False if the connection did not come from one of the listed proxies. */
    public boolean allows(AsyncPlayerPreLoginEvent event) {
        if (!settings.config().getBoolean("proxy.enabled") || allowed().isEmpty()) return true;
        try {
            return allowed().contains(event.getRawAddress().getHostAddress());
        } catch (NoSuchMethodError e) {
            return false;
        }
    }

    public void warn(Logger log) {
        if (settings.config().getBoolean("proxy.enabled") && !secure()) {
            log.severe("proxy.enabled is on but the connection to the proxy is not proven safe. Premium players "
                    + "will NOT skip login. Enable Velocity modern forwarding, or list your proxy IPs in "
                    + "proxy.allowed-addresses.");
        }
    }
}
