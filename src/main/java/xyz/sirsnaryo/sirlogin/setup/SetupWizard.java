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
import xyz.sirsnaryo.sirlogin.platform.Tasks;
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
            new Step("network", "proxy.enabled", List.of("false", "true")),
            new Step("mode", "interface.mode", List.of("dialog", "chat")),
            new Step("timing", "interface.dialog-timing", List.of("before-join", "after-join")),
            new Step("premium", "premium.enabled", List.of("true", "false")),
            new Step("location", "join-location.mode", List.of("normal", "always", "return")),
            new Step("session", "login.session-minutes", List.of("0", "60", "1440")),
            new Step("protection", "", List.of("relaxed", "normal", "strict")),
            new Step("hide", "", List.of("true", "false")),
            new Step("confirm", "", List.of("finish", "restart")));

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AuthService auth;
    private final boolean paper;
    private final Runnable applyPremium;
    private final Tasks tasks;
    private final Map<UUID, Map<String, String>> answers = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private String code;
    private int badCodes;

    public SetupWizard(JavaPlugin plugin, Settings settings, AuthService auth, boolean paper, Runnable applyPremium, Tasks tasks) {
        this.tasks = tasks;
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
            if (step.name().equals("premium") && "true".equals(chosen.get("network"))) continue;
            return step;
        }
        return null;
    }

    public void trust(Player player) {
        answers.put(player.getUniqueId(), new LinkedHashMap<>());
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
        if (step.name().equals("confirm")) {
            chosen.forEach((name, value) -> settings.send(player, "setup-" + name + "-" + value));
        }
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
        settings.sound(player, "prompt");
        if (value.equals("finish")) {
            finish(player, chosen);
            return;
        }
        if (value.equals("restart")) chosen.clear();
        else chosen.put(name, value);
        show(player);
    }

    private void finish(Player player, Map<String, String> chosen) {
        try {
            settings.load();
            var config = settings.config();
            if (!paper) config.set("interface.mode", "chat");
            for (Step step : STEPS) {
                String value = chosen.get(step.name());
                if (value == null || step.path().isEmpty()) continue;
                Object typed = step.name().equals("premium") || step.name().equals("network") ? Boolean.valueOf(value)
                        : step.name().equals("session") ? Integer.valueOf(value) : value;
                config.set(step.path(), typed);
            }
            boolean hide = Boolean.parseBoolean(chosen.get("hide"));
            config.set("security.hide-players", hide);
            config.set("security.hide-inventory", hide);
            config.set("security.hide-join-messages", hide);
            int[] limits = switch (chosen.get("protection")) {
                case "relaxed" -> new int[]{20, 5, 10, 100, 0};
                case "strict" -> new int[]{5, 30, 3, 20, 2};
                default -> new int[]{8, 10, 4, 40, 3};
            };
            config.set("security.lockout.max-failures", limits[0]);
            config.set("security.lockout.minutes", limits[1]);
            config.set("security.join-limit.per-ip", limits[2]);
            config.set("security.join-limit.global", limits[3]);
            config.set("security.join-limit.max-online-per-ip", limits[4]);
            config.set("setup.completed", true);
            settings.save();
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save the setup", e);
            return;
        }
        answers.remove(player.getUniqueId());
        code = null;
        // Only carry OP over from the offline-mode entry of this name (premium UUIDs differ). Never grant new OP.
        UUID offline = UUID.nameUUIDFromBytes(("OfflinePlayer:" + player.getName())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (Bukkit.getOfflinePlayer(offline).isOp()) tasks.global(() -> player.setOp(true));
        applyPremium.run();
        settings.send(player, "setup-done");
        auth.finishSetup(player, !"false".equals(chosen.get("premium")));
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (settings.setupDone() || !auth.isLocked(player)) return;
        event.setCancelled(true);
        String typed = event.getMessage().trim();
        tasks.run(player, () -> {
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
