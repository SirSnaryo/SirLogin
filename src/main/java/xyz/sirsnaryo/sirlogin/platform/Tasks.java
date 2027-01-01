package xyz.sirsnaryo.sirlogin.platform;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.function.Consumer;

/** Runs work on the right thread: region schedulers on Paper, Leaf, Folia and Canvas, BukkitScheduler elsewhere. */
public final class Tasks {
    private final JavaPlugin plugin;
    private final boolean regions;

    public Tasks(JavaPlugin plugin) {
        this.plugin = plugin;
        boolean found = true;
        try {
            Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask");
        } catch (ClassNotFoundException e) {
            found = false;
        }
        this.regions = found;
    }

    public void global(Runnable work) {
        if (!plugin.isEnabled()) return;
        if (regions) Bukkit.getGlobalRegionScheduler().execute(plugin, work);
        else Bukkit.getScheduler().runTask(plugin, work);
    }

    public void async(Runnable work) {
        if (!plugin.isEnabled()) return;
        if (regions) Bukkit.getAsyncScheduler().runNow(plugin, task -> work.run());
        else Bukkit.getScheduler().runTaskAsynchronously(plugin, work);
    }

    public void run(Player player, Runnable work) {
        run(player, work, null);
    }

    /** retired runs if the player is gone before the work could run. */
    public void run(Player player, Runnable work, Runnable retired) {
        if (!plugin.isEnabled()) return;
        if (regions) {
            if (player.getScheduler().run(plugin, task -> work.run(), retired) == null && retired != null) {
                retired.run();
            }
        } else {
            Bukkit.getScheduler().runTask(plugin, work);
        }
    }

    /** Repeats once a second on the player's thread. Returns the canceller. */
    public Runnable everySecond(Player player, Runnable work) {
        if (regions) {
            var task = player.getScheduler().runAtFixedRate(plugin, t -> work.run(), null, 20L, 20L);
            return () -> {
                if (task != null) task.cancel();
            };
        }
        var task = Bukkit.getScheduler().runTaskTimer(plugin, work, 20L, 20L);
        return task::cancel;
    }

    public void teleport(Player player, Location location, Consumer<Boolean> done) {
        if (regions) player.teleportAsync(location).thenAccept(done);
        else done.accept(player.teleport(location));
    }

    public void cancelAll() {
        if (regions) {
            Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
            Bukkit.getAsyncScheduler().cancelTasks(plugin);
        } else {
            Bukkit.getScheduler().cancelTasks(plugin);
        }
    }
}
