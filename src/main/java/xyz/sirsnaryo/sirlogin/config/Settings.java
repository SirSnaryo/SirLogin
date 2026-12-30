package xyz.sirsnaryo.sirlogin.config;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public final class Settings {
    private final JavaPlugin plugin;
    private YamlConfiguration config;
    private YamlConfiguration messages;

    public Settings(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() throws IOException, InvalidConfigurationException {
        YamlConfiguration newConfig = read("configuration.yml");
        YamlConfiguration newMessages = read("messages.yml");
        config = newConfig;
        messages = newMessages;
    }

    private YamlConfiguration read(String name) throws IOException, InvalidConfigurationException {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) plugin.saveResource(name, false);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file);
        try (var in = new InputStreamReader(plugin.getResource(name), StandardCharsets.UTF_8)) {
            yaml.setDefaults(YamlConfiguration.loadConfiguration(in));
        }
        return yaml;
    }

    public YamlConfiguration config() {
        return config;
    }

    public String text(String key) {
        String value = messages.getString(key, key)
                .replace("%min%", String.valueOf(minPassword()))
                .replace("%max%", String.valueOf(maxPassword()));
        return ChatColor.translateAlternateColorCodes('&', value);
    }

    public void send(CommandSender to, String key) {
        String text = text(key);
        if (!text.isEmpty()) to.sendMessage(text);
    }

    public void suggest(Player player, String key, String command) {
        if (!text(key).isEmpty()) click(player, ClickEvent.Action.SUGGEST_COMMAND, command, key, "click-hint");
    }

    public void click(Player player, ClickEvent.Action action, String command, String key, String hover) {
        player.spigot().sendMessage(button(action, command, key, hover));
    }

    public TextComponent button(ClickEvent.Action action, String command, String key, String hover) {
        TextComponent button = new TextComponent(TextComponent.fromLegacyText(text(key)));
        button.setClickEvent(new ClickEvent(action, command));
        button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(TextComponent.fromLegacyText(text(hover)))));
        return button;
    }

    public void copy(Player player, String key, String value) {
        TextComponent message = new TextComponent(TextComponent.fromLegacyText(text(key).replace("%value%", value)));
        message.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, value));
        message.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(TextComponent.fromLegacyText(text("copy-hint")))));
        player.spigot().sendMessage(message);
    }

    public int minPassword() {
        return Math.max(1, Math.min(30, config.getInt("password.min-length", 6)));
    }

    public int maxPassword() {
        return Math.max(minPassword(), Math.min(30, config.getInt("password.max-length", 30)));
    }

    public boolean setupDone() {
        return config.getBoolean("setup.completed", false);
    }

    public boolean dialogs() {
        return config.getString("interface.mode", "dialog").equalsIgnoreCase("dialog");
    }

    public boolean beforeJoin() {
        return config.getString("interface.dialog-timing", "before-join").equalsIgnoreCase("before-join");
    }

    public void sound(Player player, String key) {
        String sound = config.getString("sounds." + key, "");
        if (!sound.isEmpty()) player.playSound(player.getLocation(), sound, 1f, 1f);
    }

    public void save() throws IOException {
        config.save(new File(plugin.getDataFolder(), "configuration.yml"));
    }
}
