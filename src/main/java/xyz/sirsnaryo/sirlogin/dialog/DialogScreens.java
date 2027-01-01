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
import xyz.sirsnaryo.sirlogin.platform.Tasks;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class DialogScreens implements Listener {
    private static final int DIALOG_PROTOCOL = 771;
    private static final int WIDTH = 220;
    private static final Key SUBMIT = Key.key("sirlogin", "submit");
    private static final Key LEAVE = Key.key("sirlogin", "leave");
    private static final Key FORGOT = Key.key("sirlogin", "forgot");
    private static final Key BACK = Key.key("sirlogin", "back");
    private static final Key RECOVER = Key.key("sirlogin", "recover");
    private static final Key CHANGE = Key.key("sirlogin", "change");
    private static final Key CANCEL = Key.key("sirlogin", "cancel");
    private static final Set<Key> KEYS = Set.of(SUBMIT, LEAVE, FORGOT, BACK, RECOVER, CHANGE, CANCEL);

    private record Answer(Key action, String password, String confirm, String code, String old, String captcha) {
        static Answer of(Key action, DialogResponseView view) {
            return new Answer(action, read(view, "password"), read(view, "confirm"), read(view, "code"),
                    read(view, "old"), read(view, "captcha"));
        }
    }

    private static final Answer GONE = new Answer(LEAVE, "", "", "", "", "");

    private final Settings settings;
    private final AccountStore store;
    private final AuthService auth;
    private final Tasks tasks;
    private final Map<UUID, CompletableFuture<Answer>> waiting = new ConcurrentHashMap<>();
    private final Set<UUID> configuring = ConcurrentHashMap.newKeySet();

    public DialogScreens(Settings settings, AccountStore store, AuthService auth, Tasks tasks) {
        this.settings = settings;
        this.store = store;
        this.auth = auth;
        this.tasks = tasks;
    }

    private boolean supported(UUID id) {
        return !Bukkit.getPluginManager().isPluginEnabled("ViaVersion") || ViaClients.atLeast(id, DIALOG_PROTOCOL);
    }

    public boolean open(Player player, String kind, String error, int attemptsLeft) {
        if (!supported(player.getUniqueId())) return false;
        player.showDialog(build(kind, error, player.getName(), attemptsLeft));
        return true;
    }

    public void close(Player player) {
        if (supported(player.getUniqueId())) player.closeDialog();
    }

    private static Component component(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy);
    }

    private Component text(String key) {
        return component(settings.text(key));
    }

    private ActionButton button(String label, Key action) {
        return ActionButton.builder(text(label)).width(WIDTH).action(DialogAction.customClick(action, null)).build();
    }

    private DialogInput input(String key, String label, int length) {
        return DialogInput.text(key, text(label)).width(WIDTH).maxLength(length).build();
    }

    private void line(List<DialogBody> body, String text) {
        if (!text.isEmpty()) body.add(DialogBody.plainMessage(component(text), WIDTH + 60));
    }

    private Dialog build(String kind, String error, String name, int attemptsLeft) {
        Account account = store.get(name);
        List<DialogBody> body = new ArrayList<>();
        line(body, settings.text("dialog-" + kind + "-info").replace("%name%", name));
        if (error != null) line(body, settings.text(error));
        if (attemptsLeft > 0) {
            line(body, settings.text("dialog-attempts").replace("%left%", String.valueOf(attemptsLeft)));
        }

        List<DialogInput> inputs = new ArrayList<>();
        List<ActionButton> buttons = new ArrayList<>();
        switch (kind) {
            case "register" -> {
                inputs.add(input("password", "dialog-password", 64));
                inputs.add(input("confirm", "dialog-confirm", 64));
                if (auth.captchaOn()) {
                    line(body, settings.text("captcha").replace("%code%", auth.captchaCode(name)));
                    inputs.add(input("captcha", "dialog-captcha", 8));
                }
                buttons.add(button("dialog-register-button", SUBMIT));
                buttons.add(button("dialog-leave", LEAVE));
            }
            case "recover" -> {
                inputs.add(input("code", "dialog-recovery-code", 32));
                inputs.add(input("password", "dialog-new-password", 64));
                inputs.add(input("confirm", "dialog-confirm", 64));
                buttons.add(button("dialog-submit", RECOVER));
                buttons.add(button("dialog-back", BACK));
            }
            case "change" -> {
                inputs.add(input("old", "dialog-old-password", 64));
                inputs.add(input("password", "dialog-new-password", 64));
                inputs.add(input("confirm", "dialog-confirm", 64));
                buttons.add(button("dialog-submit", CHANGE));
                buttons.add(button("dialog-back", CANCEL));
            }
            default -> {
                inputs.add(input("password", "dialog-password", 64));
                if (account != null && !account.totp().isEmpty()) inputs.add(input("code", "dialog-code", 6));
                buttons.add(button("dialog-login-button", SUBMIT));
                if (account != null && !account.recovery().isEmpty()) buttons.add(button("dialog-forgot", FORGOT));
                buttons.add(button("dialog-leave", LEAVE));
            }
        }
        DialogBase base = DialogBase.builder(text("dialog-" + kind))
                .canCloseWithEscape(false).body(body).inputs(inputs).build();
        return Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.multiAction(buttons).columns(1).build()));
    }

    @EventHandler
    public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
        if (!settings.setupDone() || !settings.dialogs() || !settings.beforeJoin()) return;
        PlayerConfigurationConnection connection = event.getConnection();
        UUID id = connection.getProfile().getId();
        String name = connection.getProfile().getName();
        InetSocketAddress address = connection.getClientAddress();
        if (id == null || name == null || address == null) return;
        if (Bukkit.getPlayer(id) != null) return; // reconfiguration of someone already playing
        if (!supported(id) || !auth.needsPassword(id, name, address)) return;
        if (!configuring.add(id)) {
            connection.disconnect(text("already-online"));
            return;
        }

        boolean registered = store.get(name) != null;
        String ip = address.getAddress().getHostAddress();
        int max = settings.config().getInt("login.max-attempts", 3);
        long deadline = System.currentTimeMillis()
                + Math.max(10, settings.config().getInt("login.timeout-seconds", 60)) * 1000L;
        int attempts = 0;
        String error = null;
        String kind = registered ? "login" : "register";
        try {
            while (true) {
                CompletableFuture<Answer> future = new CompletableFuture<>();
                waiting.put(id, future);
                connection.getAudience().showDialog(build(kind, error, name,
                        attempts == 0 ? 0 : Math.max(1, max - attempts)));
                Answer answer = future.get(deadline - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
                if (answer.action().equals(LEAVE)) {
                    connection.disconnect(text("must-login"));
                    return;
                }
                if (answer.action().equals(FORGOT) || answer.action().equals(BACK)) {
                    kind = answer.action().equals(FORGOT) ? "recover" : "login";
                    error = null;
                    continue;
                }
                if (answer.action().equals(RECOVER)) {
                    error = auth.tryRecover(name, ip, answer.code(), answer.password(), answer.confirm());
                } else if (!registered && auth.captchaOn() && !auth.solveCaptcha(name, answer.captcha())) {
                    error = "wrong-captcha";
                } else {
                    error = registered ? auth.tryLogin(name, ip, answer.password(), answer.code())
                            : auth.tryRegister(name, ip, answer.password(), answer.confirm());
                }
                if (error == null) {
                    auth.passedBeforeJoin(name, address, !registered);
                    return;
                }
                if (error.equals("locked-out")) {
                    connection.disconnect(text(error));
                    return;
                }
                if (error.startsWith("wrong-") && ++attempts >= max) {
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
            configuring.remove(id);
        }
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key key = event.getIdentifier();
        if (!KEYS.contains(key)) return;
        DialogResponseView view = event.getDialogResponseView();
        Answer answer = view == null ? new Answer(key, "", "", "", "", "") : Answer.of(key, view);
        if (event.getCommonConnection() instanceof PlayerConfigurationConnection connection) {
            CompletableFuture<Answer> future = waiting.get(connection.getProfile().getId());
            if (future != null) future.complete(answer);
        } else if (event.getCommonConnection() instanceof PlayerGameConnection connection) {
            Player player = connection.getPlayer();
            tasks.run(player, () -> handle(player, answer));
        }
    }

    private void handle(Player player, Answer answer) {
        if (!player.isOnline()) return;
        Key action = answer.action();
        if (action.equals(CANCEL)) {
            if (!auth.isLocked(player)) player.closeDialog();
        } else if (action.equals(CHANGE)) {
            if (auth.isLocked(player) || !player.hasPermission("sirlogin.changepassword")) return;
            if (!answer.password().equals(answer.confirm())) {
                open(player, "change", "password-mismatch", 0);
            } else {
                auth.changePassword(player, answer.old(), answer.password());
            }
        } else if (!auth.isLocked(player) || auth.inSetup(player)) {
            return;
        } else if (action.equals(LEAVE)) {
            player.kickPlayer(settings.text("must-login"));
        } else if (action.equals(FORGOT)) {
            open(player, "recover", null, 0);
        } else if (action.equals(BACK)) {
            auth.reopen(player);
        } else if (action.equals(RECOVER)) {
            if (player.hasPermission("sirlogin.recover")) {
                auth.recover(player, answer.code(), answer.password(), answer.confirm());
            }
        } else if (store.get(player.getName()) != null) {
            auth.login(player, answer.password(), answer.code());
        } else {
            auth.register(player, answer.password(), answer.confirm(), answer.captcha());
        }
    }

    @EventHandler
    public void onClose(PlayerConnectionCloseEvent event) {
        CompletableFuture<Answer> future = waiting.get(event.getPlayerUniqueId());
        if (future != null) future.complete(GONE);
        auth.forget(event.getPlayerName());
    }

    private static String read(DialogResponseView view, String key) {
        String value = view.getText(key);
        return value == null ? "" : value;
    }
}
