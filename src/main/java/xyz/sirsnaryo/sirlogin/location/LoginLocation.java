package xyz.sirsnaryo.sirlogin.location;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.platform.Tasks;
import xyz.sirsnaryo.sirlogin.config.Settings;

public final class LoginLocation {
    private final Settings settings;
    private final NamespacedKey back;
    private final Tasks tasks;

    public LoginLocation(JavaPlugin plugin, Settings settings, Tasks tasks) {
        this.tasks = tasks;
        this.settings = settings;
        this.back = new NamespacedKey(plugin, "return-location");
    }

    private String mode() {
        return settings.config().getString("join-location.mode", "normal");
    }

    private Location spawn() {
        ConfigurationSection s = settings.config().getConfigurationSection("join-location.spawn");
        World world = s == null ? null : Bukkit.getWorld(s.getString("world", ""));
        if (world == null) return Bukkit.getWorlds().get(0).getSpawnLocation();
        return new Location(world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    public void onJoin(Player player) {
        if (mode().equalsIgnoreCase("always")) tasks.teleport(player, spawn(), done -> { });
    }

    public void hold(Player player) {
        if (!mode().equalsIgnoreCase("return")) return;
        var data = player.getPersistentDataContainer();
        if (!data.has(back, PersistentDataType.STRING)) {
            Location l = player.getLocation();
            data.set(back, PersistentDataType.STRING, l.getWorld().getName() + ";" + l.getX() + ";" + l.getY()
                    + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch());
        }
        tasks.teleport(player, spawn(), done -> { });
    }

    public void restore(Player player) {
        var data = player.getPersistentDataContainer();
        String saved = data.get(back, PersistentDataType.STRING);
        if (saved == null) return;
        String[] p = saved.split(";");
        World world = Bukkit.getWorld(p[0]);
        if (world == null) {
            data.remove(back);
            return;
        }
        Location target = new Location(world, Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                Double.parseDouble(p[3]), Float.parseFloat(p[4]), Float.parseFloat(p[5]));
        tasks.teleport(player, target, done -> {
            if (done) tasks.run(player, () -> data.remove(back));
        });
    }
}
