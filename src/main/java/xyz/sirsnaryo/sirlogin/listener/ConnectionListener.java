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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ConnectionListener implements Listener {
    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final Set<String> online = ConcurrentHashMap.newKeySet();

    private final boolean paper;

    public ConnectionListener(Settings settings, AccountStore store, AuthService auth, boolean paper) {
        this.paper = paper;
        this.settings = settings;
        this.store = store;
        this.auth = auth;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!store.refresh(event.getName())) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("database-error"));
            return;
        }
        Account account = store.get(event.getName());
        if (online.contains(event.getName().toLowerCase(Locale.ROOT))) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, settings.text("already-online"));
        } else if (account != null && !account.name().equals(event.getName())) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    settings.text("wrong-case").replace("%name%", account.name()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPremiumProfile(AsyncPlayerPreLoginEvent event) {
        AuthService.Premium proof = auth.premiumProof(event.getName(), event.getAddress());
        if (proof != null && paper && settings.config().getBoolean("premium.use-premium-uuid", true)) {
            PremiumProfiles.apply(event, proof);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        online.add(event.getPlayer().getName().toLowerCase(Locale.ROOT));
        auth.join(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        online.remove(event.getPlayer().getName().toLowerCase(Locale.ROOT));
        auth.unlock(event.getPlayer());
    }
}
