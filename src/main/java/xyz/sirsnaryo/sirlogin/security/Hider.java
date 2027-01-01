package xyz.sirsnaryo.sirlogin.security;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.platform.Tasks;
import xyz.sirsnaryo.sirlogin.config.Settings;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class Hider implements Listener {
    private final JavaPlugin plugin;
    private final Settings settings;
    private final Predicate<Player> locked;
    private final Map<UUID, String> messages = new ConcurrentHashMap<>();
    private final Tasks tasks;
    private Consumer<Player> inventory;

    public Hider(JavaPlugin plugin, Settings settings, Predicate<Player> locked, Tasks tasks) {
        this.tasks = tasks;
        this.plugin = plugin;
        this.settings = settings;
        this.locked = locked;
    }

    public void useInventoryHider(Consumer<Player> clear) {
        inventory = clear;
    }

    public void hide(Player player) {
        if (settings.config().getBoolean("security.hide-players", true)) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.equals(player)) continue;
                player.hidePlayer(plugin, other);
                tasks.run(other, () -> other.hidePlayer(plugin, player));
            }
        }
        if (inventory != null && settings.config().getBoolean("security.hide-inventory", true)) {
            inventory.accept(player);
        }
    }

    public void reveal(Player player) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player) || locked.test(other)) continue;
            player.showPlayer(plugin, other);
            tasks.run(other, () -> other.showPlayer(plugin, player));
        }
        player.updateInventory();
    }

    public void announce(Player player) {
        String message = messages.remove(player.getUniqueId());
        if (message != null) Bukkit.broadcastMessage(message);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (settings.config().getBoolean("security.hide-players", true)) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.equals(joined) && locked.test(other)) {
                    tasks.run(other, () -> other.hidePlayer(plugin, joined));
                    joined.hidePlayer(plugin, other);
                }
            }
        }
        if (locked.test(joined) && settings.config().getBoolean("security.hide-join-messages", true)) {
            if (event.getJoinMessage() != null) messages.put(joined.getUniqueId(), event.getJoinMessage());
            event.setJoinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        messages.remove(event.getPlayer().getUniqueId());
        if (locked.test(event.getPlayer()) && settings.config().getBoolean("security.hide-join-messages", true)) {
            event.setQuitMessage(null);
        }
    }
}
