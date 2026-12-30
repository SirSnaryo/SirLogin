package xyz.sirsnaryo.sirlogin.setup;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class SetupWizard implements Listener {
    private record Step(String name, String path, List<String> values) {
    }

    private static final List<Step> STEPS = List.of(
            new Step("mode", "interface.mode", List.of("dialog", "chat")),
            new Step("timing", "interface.dialog-timing", List.of("before-join", "after-join")),
            new Step("premium", "premium.enabled", List.of("true", "false")),
            new Step("location", "join-location.mode", List.of("normal", "always", "return")),
            new Step("session", "login.session-minutes", List.of("0", "60", "1440")));

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AuthService auth;
    private final boolean paper;
    private final Runnable applyPremium;
    private final Map<UUID, Map<String, String>> answers = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private String code;
    private int badCodes;

    public SetupWizard(JavaPlugin plugin, Settings settings, AuthService auth, boolean paper, Runnable applyPremium) {
        this.plugin = plugin;
        this.settings = settings;
        this.auth = auth;
        this.paper = paper;
        this.applyPremium = applyPremium;
        if (!settings.setupDone()) newCode();
    }

    private void newCode() {
        code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        badCodes = 0;
        plugin.getLogger().warning("Setup code: " + code + " (join as an operator and type it in chat)");
    }

    private Step next(Map<String, String> chosen) {
        for (Step step : STEPS) {
            if (chosen.containsKey(step.name())) continue;
            if (step.name().equals("mode") && !paper) continue;
            if (step.name().equals("timing") && !"dialog".equals(chosen.get("mode"))) continue;
            return step;
        }
        return null;
    }

    public void show(Player player) {
        Map<String, String> chosen = answers.get(player.getUniqueId());
        if (chosen == null) {
            if (code == null) newCode();
            settings.send(player, "setup-code");
            return;
        }
        Step step = next(chosen);
        if (step == null) return;
        settings.send(player, "setup-" + step.name());
        TextComponent row = new TextComponent("");
        for (String value : step.values()) {
            String key = "setup-" + step.name() + "-" + value;
            row.addExtra(settings.button(ClickEvent.Action.RUN_COMMAND,
                    "/loginadmin setup " + step.name() + " " + value, key, key + "-hover"));
            row.addExtra(" ");
        }
        player.spigot().sendMessage(row);
    }

    public void choose(Player player, String name, String value) {
        Map<String, String> chosen = answers.get(player.getUniqueId());
        if (chosen == null) return;
        Step step = next(chosen);
        if (step == null || !step.name().equals(name) || !step.values().contains(value)) return;
        chosen.put(name, value);
        settings.sound(player, "prompt");
        if (next(chosen) != null) show(player);
        else finish(player, chosen);
    }

    private void finish(Player player, Map<String, String> chosen) {
        try {
            settings.load();
            var config = settings.config();
            if (!paper) config.set("interface.mode", "chat");
            for (Step step : STEPS) {
                String value = chosen.get(step.name());
                if (value == null) continue;
                Object typed = step.name().equals("premium") ? Boolean.valueOf(value)
                        : step.name().equals("session") ? Integer.valueOf(value) : value;
                config.set(step.path(), typed);
            }
            config.set("setup.completed", true);
            settings.save();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save the setup", e);
            return;
        }
        answers.remove(player.getUniqueId());
        code = null;
        player.setOp(true);
        applyPremium.run();
        settings.send(player, "setup-done");
        auth.finishSetup(player, Boolean.parseBoolean(chosen.get("premium")));
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (settings.setupDone() || !auth.isLocked(player)) return;
        event.setCancelled(true);
        String typed = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || !auth.inSetup(player) || answers.containsKey(player.getUniqueId())) return;
            if (typed.equals(code)) {
                answers.put(player.getUniqueId(), new LinkedHashMap<>());
                show(player);
                return;
            }
            settings.send(player, "setup-wrong-code");
            settings.sound(player, "wrong");
            if (++badCodes >= 5) {
                newCode();
                player.kickPlayer(settings.text("too-many-attempts"));
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        answers.remove(event.getPlayer().getUniqueId());
    }
}
