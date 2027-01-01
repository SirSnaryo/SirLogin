package xyz.sirsnaryo.sirlogin.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ConnectionListener implements Listener {
    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final Map<String, String> addresses = new ConcurrentHashMap<>();

    private final boolean paper;

    public ConnectionListener(Settings settings, AccountStore store, AuthService auth, boolean paper) {
        this.paper = paper;
        this.settings = settings;
        this.store = store;
        this.auth = auth;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        String ip = event.getAddress().getHostAddress();
        int perIp = settings.config().getInt("security.join-limit.max-online-per-ip", 3);
        if (!auth.trust().allows(event)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("proxy-only"));
            return;
        }
        String pattern = settings.config().getString("security.name-pattern", "");
        if (!pattern.isEmpty() && !event.getName().matches(pattern)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("bad-name"));
            return;
        }
        String refused = auth.guard().lockedOut(ip) ? "locked-out"
                : !auth.guard().admit(ip) ? "too-fast"
                : perIp > 0 && addresses.values().stream().filter(ip::equals).count() >= perIp ? "too-many-online"
                : null;
        if (refused != null) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text(refused));
            return;
        }
        if (!store.refresh(event.getName())) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("database-error"));
            return;
        }
        Account account = store.get(event.getName());
        if (addresses.containsKey(event.getName().toLowerCase(Locale.ROOT))) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("already-online"));
        } else if (account != null && account.lastLogin() > 0 && !account.name().equals(event.getName())) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    settings.text("wrong-case").replace("%name%", account.name()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPremiumProfile(AsyncPlayerPreLoginEvent event) {
        AuthService.Premium proof = auth.premiumProof(event.getName(), event.getAddress());
        if (proof != null && paper && settings.config().getBoolean("premium.use-premium-uuid", true)) {
            // Opt-in players already have data under their offline UUID: keep it, add only the skin.
            PremiumProfiles.apply(event, proof, auth.optIn() ? event.getUniqueId() : proof.id());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        addresses.put(event.getPlayer().getName().toLowerCase(Locale.ROOT), AuthService.ip(event.getPlayer()));
        auth.join(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        addresses.remove(event.getPlayer().getName().toLowerCase(Locale.ROOT));
        auth.leave(event.getPlayer());
    }
}
