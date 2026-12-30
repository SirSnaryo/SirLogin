package xyz.sirsnaryo.sirlogin.dialog;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class DialogScreens implements Listener {
    private static final int DIALOG_PROTOCOL = 771;
    private static final Key SUBMIT = Key.key("sirlogin", "submit");
    private static final Key LEAVE = Key.key("sirlogin", "leave");

    private record Answer(String password, String confirm, String code) {
    }

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final Map<UUID, CompletableFuture<Answer>> waiting = new ConcurrentHashMap<>();

    public DialogScreens(JavaPlugin plugin, Settings settings, AccountStore store, AuthService auth) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.auth = auth;
    }

    private boolean supported(UUID id) {
        return !Bukkit.getPluginManager().isPluginEnabled("ViaVersion") || ViaClients.atLeast(id, DIALOG_PROTOCOL);
    }

    public void open(Player player, String prompt, String error) {
        if (supported(player.getUniqueId())) {
            player.showDialog(build(prompt, error, player.getName()));
        }
    }

    public void close(Player player) {
        if (supported(player.getUniqueId())) player.closeDialog();
    }

    private Component text(String key) {
        return LegacyComponentSerializer.legacySection().deserialize(settings.text(key));
    }

    private ActionButton button(String label, Key action) {
        return ActionButton.builder(text(label)).action(DialogAction.customClick(action, null)).build();
    }

    private Dialog build(String kind, String error, String name) {
        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("password", text("dialog-password")).maxLength(64).build());
        if (kind.equals("register")) {
            inputs.add(DialogInput.text("confirm", text("dialog-confirm")).maxLength(64).build());
        }
        if (kind.equals("login") && store.get(name) != null && !store.get(name).totp().isEmpty()) {
            inputs.add(DialogInput.text("code", text("dialog-code")).maxLength(6).build());
        }
        List<DialogBody> body = error == null ? List.of() : List.of(DialogBody.plainMessage(text(error)));
        DialogBase base = DialogBase.builder(text("dialog-" + kind))
                .canCloseWithEscape(false).body(body).inputs(inputs).build();
        return Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.confirmation(button("dialog-submit", SUBMIT), button("dialog-leave", LEAVE))));
    }

    @EventHandler
    public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
        if (!settings.setupDone() || !settings.dialogs() || !settings.beforeJoin()) return;
        PlayerConfigurationConnection connection = event.getConnection();
        UUID id = connection.getProfile().getId();
        String name = connection.getProfile().getName();
        InetSocketAddress address = connection.getClientAddress();
        if (id == null || name == null || address == null) return;
        if (!supported(id) || !auth.needsPassword(id, name, address)) return;

        boolean registered = store.get(name) != null;
        String ip = address.getAddress().getHostAddress();
        long deadline = System.currentTimeMillis()
                + Math.max(10, settings.config().getInt("login.timeout-seconds", 60)) * 1000L;
        int attempts = 0;
        String error = null;
        try {
            while (true) {
                CompletableFuture<Answer> future = new CompletableFuture<>();
                waiting.put(id, future);
                connection.getAudience().showDialog(build(registered ? "login" : "register", error, name));
                Answer answer = future.get(deadline - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
                if (answer == null) {
                    connection.disconnect(text("must-login"));
                    return;
                }
                error = registered ? auth.tryLogin(name, ip, answer.password(), answer.code())
                        : auth.tryRegister(name, ip, answer.password(), answer.confirm());
                if (error == null) {
                    auth.passedBeforeJoin(name, address, !registered);
                    return;
                }
                if (error.equals("locked-out")) {
                    connection.disconnect(text(error));
                    return;
                }
                if (error.startsWith("wrong-")
                        && ++attempts >= settings.config().getInt("login.max-attempts", 3)) {
                    connection.disconnect(text("too-many-attempts"));
                    return;
                }
            }
        } catch (TimeoutException e) {
            connection.disconnect(text("timeout"));
        } catch (ExecutionException e) {
            connection.disconnect(text("database-error"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            connection.disconnect(text("database-error"));
        } finally {
            waiting.remove(id);
        }
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key key = event.getIdentifier();
        if (!key.equals(SUBMIT) && !key.equals(LEAVE)) return;
        DialogResponseView view = event.getDialogResponseView();
        if (event.getCommonConnection() instanceof PlayerConfigurationConnection connection) {
            CompletableFuture<Answer> future = waiting.get(connection.getProfile().getId());
            if (future == null) return;
            future.complete(key.equals(LEAVE) || view == null ? null
                    : new Answer(read(view, "password"), read(view, "confirm"), read(view, "code")));
        } else if (event.getCommonConnection() instanceof PlayerGameConnection connection) {
            Player player = connection.getPlayer();
            boolean leave = key.equals(LEAVE) || view == null;
            String password = leave ? "" : read(view, "password");
            String confirm = leave ? "" : read(view, "confirm");
            String code = leave ? "" : read(view, "code");
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline() || !auth.isLocked(player)) return;
                if (leave) player.kickPlayer(settings.text("must-login"));
                else if (store.get(player.getName()) != null) auth.login(player, password, code);
                else auth.register(player, password, confirm);
            });
        }
    }

    @EventHandler
    public void onClose(PlayerConnectionCloseEvent event) {
        CompletableFuture<Answer> future = waiting.get(event.getPlayerUniqueId());
        if (future != null) future.complete(null);
    }

    private static String read(DialogResponseView view, String key) {
        String value = view.getText(key);
        return value == null ? "" : value;
    }
}
