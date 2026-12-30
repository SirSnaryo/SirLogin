package xyz.sirsnaryo.sirlogin.auth;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import xyz.sirsnaryo.sirlogin.config.Settings;
import xyz.sirsnaryo.sirlogin.dialog.DialogScreens;
import xyz.sirsnaryo.sirlogin.location.LoginLocation;
import xyz.sirsnaryo.sirlogin.security.Guard;
import xyz.sirsnaryo.sirlogin.security.Hider;
import xyz.sirsnaryo.sirlogin.setup.SetupWizard;
import xyz.sirsnaryo.sirlogin.storage.Account;
import xyz.sirsnaryo.sirlogin.storage.AccountStore;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class AuthService {
    private static final long PROOF_LIFETIME = TimeUnit.MINUTES.toMillis(2);

    private static final class Pending {
        BukkitTask task;
        int attempts;
        int seconds;
        boolean setup;
        PermissionAttachment access;
    }

    private record Passed(InetSocketAddress address, boolean registered) {
    }

    public record Premium(InetSocketAddress address, UUID id, String textures, String signature, long time) {
    }

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AccountStore store;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, Premium> premium = new ConcurrentHashMap<>();
    private final Map<String, Passed> passed = new ConcurrentHashMap<>();
    private final Map<UUID, Player> working = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor hashing = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100));
    private final LoginLocation location;
    private final Guard guard;
    private final Hider hider;
    private final Map<UUID, String> newSecrets = new ConcurrentHashMap<>();
    private SetupWizard wizard;
    private DialogScreens dialogs;

    public AuthService(JavaPlugin plugin, Settings settings, AccountStore store) {
        this.plugin = plugin;
        this.settings = settings;
        this.store = store;
        this.location = new LoginLocation(plugin, settings);
        this.guard = new Guard(settings);
        this.hider = new Hider(plugin, settings, this::isLocked);
    }

    public void useSetup(SetupWizard setup) {
        wizard = setup;
    }

    public void useDialogs(DialogScreens screens) {
        dialogs = screens;
    }

    public void markPremium(String name, Premium proof) {
        long now = System.currentTimeMillis();
        premium.values().removeIf(p -> now - p.time() > PROOF_LIFETIME);
        premium.put(name.toLowerCase(Locale.ROOT), proof);
    }

    public Premium premiumProof(String name, InetAddress address) {
        Premium proof = premium.get(name.toLowerCase(Locale.ROOT));
        return proof != null && proof.address().getAddress().equals(address) ? proof : null;
    }

    public boolean isLocked(Player player) {
        return pending.containsKey(player.getUniqueId());
    }

    public static String ip(Player player) {
        InetSocketAddress address = player.getAddress();
        return address == null ? "" : address.getAddress().getHostAddress();
    }

    private boolean bedrock(UUID id) {
        return settings.config().getBoolean("bedrock.skip-authentication", true) && id.getMostSignificantBits() == 0;
    }

    private boolean session(Account account, String ip) {
        long length = TimeUnit.MINUTES.toMillis(settings.config().getLong("login.session-minutes", 0));
        return account != null && account.lastIp().equals(ip)
                && System.currentTimeMillis() - account.lastLogin() < length;
    }

    private boolean proxyPremium(UUID id) {
        return settings.config().getBoolean("proxy.enabled") && id.version() == 4;
    }

    public Guard guard() {
        return guard;
    }

    public Hider hider() {
        return hider;
    }

    public boolean needsPassword(UUID id, String name, InetSocketAddress address) {
        Account account = store.get(name);
        Premium proof = premium.get(name.toLowerCase(Locale.ROOT));
        if (bedrock(id) || proxyPremium(id) || proof != null && proof.address().equals(address)) return false;
        return account == null || !account.premium() && !session(account, address.getAddress().getHostAddress());
    }

    public void passedBeforeJoin(String name, InetSocketAddress address, boolean registered) {
        passed.put(name.toLowerCase(Locale.ROOT), new Passed(address, registered));
    }

    public void join(Player player) {
        String key = player.getName().toLowerCase(Locale.ROOT);
        InetSocketAddress address = player.getAddress();
        Premium proof = premium.remove(key);
        Passed before = passed.remove(key);
        boolean verified = proof != null && proof.address().equals(address) || proxyPremium(player.getUniqueId());
        if (verified) {
            store.put(new Account(player.getName(), "", true, ip(player), ip(player), System.currentTimeMillis(),
                    "", ""));
        }
        if (!settings.setupDone()) {
            UUID offline = UUID.nameUUIDFromBytes(("OfflinePlayer:" + player.getName())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!player.isOp() && !player.hasPermission("sirlogin.admin")
                    && !Bukkit.getOfflinePlayer(offline).isOp()) {
                player.kickPlayer(settings.text("setup-pending"));
                return;
            }
            if (verified || !settings.config().getBoolean("setup.require-code", true)) wizard.trust(player);
            lock(player, true);
            return;
        }
        location.onJoin(player);
        if (bedrock(player.getUniqueId())) {
            welcome(player, "bedrock");
            return;
        }
        Account account = store.get(player.getName());
        if (verified) {
            welcome(player, "premium");
        } else if (account != null && account.premium()) {
            player.kickPlayer(settings.text("premium-required"));
        } else if (before != null && before.address().equals(address)) {
            welcome(player, before.registered() ? "registered" : "logged-in");
        } else if (session(account, ip(player))) {
            welcome(player, "session");
        } else {
            lock(player, false);
        }
    }

    private void welcome(Player player, String message) {
        location.restore(player);
        settings.send(player, message);
        settings.sound(player, "success");
        if (settings.config().getBoolean("join.title", true)) {
            player.sendTitle(settings.text("title-success"), settings.text("subtitle-success"), 10, 50, 10);
        }
        hider.announce(player);
        String commands = message.equals("registered") ? "commands.after-register" : "commands.after-login";
        for (String command : settings.config().getStringList(commands)) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", player.getName()));
        }
    }

    private void prompt(Player player, Pending state) {
        if (state.setup) {
            wizard.show(player);
            return;
        }
        String key = store.get(player.getName()) != null ? "login" : "register";
        settings.suggest(player, key, "/" + key + " ");
    }

    public void lock(Player player, boolean setup) {
        Pending state = new Pending();
        state.setup = setup;
        pending.put(player.getUniqueId(), state);
        int timeout = Math.max(10, settings.config().getInt("login.timeout-seconds", 60));
        int reminder = Math.max(1, settings.config().getInt("login.reminder-seconds", 5));
        if (settings.config().getBoolean("join.blindness", true)) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                    setup ? Integer.MAX_VALUE : (timeout + 5) * 20, 0, false, false));
        }
        if (settings.config().getBoolean("join.title", true)) {
            String kind = setup ? "setup" : store.get(player.getName()) != null ? "login" : "register";
            player.sendTitle(settings.text("title-" + kind), settings.text("subtitle-" + kind), 10, timeout * 20, 10);
        }
        if (setup) {
            state.access = player.addAttachment(plugin, "sirlogin.admin", true);
            player.updateCommands();
        } else {
            location.hold(player);
        }
        hider.hide(player);
        prompt(player, state);
        settings.sound(player, "prompt");
        openDialog(player, state, null);
        state.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            state.seconds++;
            if (!state.setup && state.seconds >= timeout) {
                player.kickPlayer(settings.text("timeout"));
            } else if (state.seconds % (state.setup ? 30 : reminder) == 0) {
                prompt(player, state);
            }
        }, 20, 20);
    }

    private void openDialog(Player player, Pending state, String error) {
        if (dialogs != null && !state.setup && settings.dialogs()) {
            dialogs.open(player, store.get(player.getName()) != null ? "login" : "register", error);
        }
    }

    public void unlock(Player player) {
        Pending state = pending.remove(player.getUniqueId());
        if (state == null) return;
        state.task.cancel();
        if (state.access != null) {
            player.removeAttachment(state.access);
            player.updateCommands();
        }
        location.restore(player);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.resetTitle();
        hider.reveal(player);
        if (dialogs != null) dialogs.close(player);
    }

    public boolean inSetup(Player player) {
        Pending state = pending.get(player.getUniqueId());
        return state != null && state.setup;
    }

    public void finishSetup(Player player, boolean usePremium) {
        unlock(player);
        location.onJoin(player);
        Account account = store.get(player.getName());
        if (account != null && account.premium()) {
            if (usePremium) {
                welcome(player, "premium");
                return;
            }
            store.remove(player.getName());
        }
        if (store.get(player.getName()) == null) lock(player, false);
    }

    public void forceLogin(CommandSender sender, Player player) {
        Account account = store.get(player.getName());
        if (inSetup(player) || !isLocked(player)) return;
        if (account == null) {
            settings.send(sender, "unknown-account");
            return;
        }
        store.put(account.loggedIn(player.getName(), ip(player), account.hash()));
        unlock(player);
        welcome(player, "logged-in");
        settings.send(sender, "admin-done");
    }

    public void forceLogout(CommandSender sender, Player player) {
        Account account = store.get(player.getName());
        if (account == null || account.premium() || isLocked(player)) return;
        store.put(account.withoutSession());
        lock(player, false);
        settings.send(sender, "admin-done");
    }

    public void adminPassword(CommandSender sender, String name, String password, boolean create) {
        Account account = store.get(name);
        if (create == (account != null)) {
            settings.send(sender, create ? "already-registered" : "unknown-account");
            return;
        }
        if (account != null && account.premium()) {
            settings.send(sender, "premium-no-password");
            return;
        }
        String problem = !name.matches("[A-Za-z0-9_]{1,16}") ? "unknown-account"
                : PasswordPolicy.problem(password, name, settings);
        if (problem != null) {
            settings.send(sender, problem);
            return;
        }
        try {
            hashing.execute(() -> {
                String hash = PasswordHasher.hash(password);
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (store.get(name) != account) {
                        settings.send(sender, "busy");
                        return;
                    }
                    store.put(account == null ? new Account(name, hash, false, "", "", 0, "", "")
                            : account.withHash(hash).withSecurity("", "").withoutSession());
                    settings.send(sender, "admin-done");
                });
            });
        } catch (RejectedExecutionException e) {
            settings.send(sender, "busy");
        }
    }

    public String tryLogin(String name, String ip, String password, String code) {
        if (guard.lockedOut(ip)) return "locked-out";
        Account account = store.get(name);
        if (account == null) return "not-registered";
        if (!PasswordHasher.matches(password, account.hash())) {
            guard.fail(ip);
            return "wrong-password";
        }
        if (!account.totp().isEmpty()) {
            if (code.isEmpty()) return "totp-required";
            if (!Totp.matches(account.totp(), code, System.currentTimeMillis() / 1000)) {
                guard.fail(ip);
                return "wrong-code";
            }
        }
        String hash = account.hash().startsWith("$SHA$") ? PasswordHasher.hash(password) : account.hash();
        if (store.get(name) != account) return "busy";
        guard.succeed(ip);
        store.put(account.loggedIn(name, ip, hash));
        return null;
    }

    public String tryRegister(String name, String ip, String password, String confirm) {
        if (store.get(name) != null) return "already-registered";
        if (!password.equals(confirm)) return "password-mismatch";
        String problem = PasswordPolicy.problem(password, name, settings);
        if (problem != null) return problem;
        String hash = PasswordHasher.hash(password);
        synchronized (store) {
            if (store.get(name) != null) return "already-registered";
            int limit = settings.config().getInt("login.max-accounts-per-ip", 3);
            if (limit > 0 && store.countByRegisterIp(ip) >= limit) return "ip-limit";
            store.put(new Account(name, hash, false, ip, ip, System.currentTimeMillis(), "", ""));
        }
        return null;
    }

    public void login(Player player, String password, String code) {
        String name = player.getName();
        String ip = ip(player);
        authenticate(player, () -> tryLogin(name, ip, password, code), "logged-in");
    }

    public void register(Player player, String password, String confirm) {
        String name = player.getName();
        String ip = ip(player);
        authenticate(player, () -> tryRegister(name, ip, password, confirm), "registered");
    }

    private void authenticate(Player player, Supplier<String> attempt, String success) {
        Pending state = pending.get(player.getUniqueId());
        if (state == null || state.setup) return;
        run(player, () -> {
            String error = attempt.get();
            return error == null ? "" : error;
        }, error -> {
            if (error.isEmpty()) {
                unlock(player);
                welcome(player, success);
            } else if (error.equals("locked-out")) {
                player.kickPlayer(settings.text(error));
            } else if (error.startsWith("wrong-")
                    && ++state.attempts >= settings.config().getInt("login.max-attempts", 3)) {
                player.kickPlayer(settings.text("too-many-attempts"));
            } else {
                fail(player, state, error);
            }
        });
    }

    private void fail(Player player, Pending state, String error) {
        settings.send(player, error);
        settings.sound(player, "wrong");
        openDialog(player, state, error);
    }

    public void changePassword(Player player, String oldPassword, String newPassword) {
        Account account = store.get(player.getName());
        if (account == null) {
            settings.send(player, "not-registered");
            return;
        }
        String problem = PasswordPolicy.problem(newPassword, player.getName(), settings);
        if (problem != null) {
            settings.send(player, problem);
            return;
        }
        run(player, () -> PasswordHasher.matches(oldPassword, account.hash())
                ? PasswordHasher.hash(newPassword) : "", hash -> {
            if (hash.isEmpty()) {
                settings.send(player, "wrong-password");
            } else if (store.get(player.getName()) == account) {
                store.put(account.withHash(hash));
                settings.send(player, "password-changed");
            }
        });
    }

    public void unregister(Player player, String password) {
        Account account = store.get(player.getName());
        if (account == null || account.premium()) {
            settings.send(player, account == null ? "not-registered" : "premium-no-password");
            return;
        }
        run(player, () -> PasswordHasher.matches(password, account.hash()) ? "" : "wrong-password", error -> {
            if (!error.isEmpty()) {
                settings.send(player, error);
            } else if (store.get(player.getName()) == account) {
                store.remove(player.getName());
                player.kickPlayer(settings.text("unregistered"));
            }
        });
    }

    public void twoFactor(Player player, String[] args) {
        Account account = store.get(player.getName());
        if (account == null || account.premium()) {
            settings.send(player, account == null ? "not-registered" : "premium-no-password");
            return;
        }
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis() / 1000;
        if (args.length == 0 && account.totp().isEmpty()) {
            String secret = Totp.newSecret();
            newSecrets.put(id, secret);
            settings.copy(player, "totp-secret", secret);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("confirm")) {
            String secret = newSecrets.get(id);
            if (secret == null || !Totp.matches(secret, args[1], now)) {
                settings.send(player, "wrong-code");
                return;
            }
            newSecrets.remove(id);
            store.put(account.withSecurity(secret, account.recovery()));
            settings.send(player, "totp-on");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("off") && !account.totp().isEmpty()) {
            if (guard.lockedOut(ip(player))) {
                settings.send(player, "locked-out");
            } else if (!Totp.matches(account.totp(), args[1], now)) {
                guard.fail(ip(player));
                settings.send(player, "wrong-code");
            } else {
                store.put(account.withSecurity("", account.recovery()));
                settings.send(player, "totp-off");
            }
        }
    }

    public void createRecovery(Player player, String password) {
        Account account = store.get(player.getName());
        if (account == null || account.premium()) {
            settings.send(player, account == null ? "not-registered" : "premium-no-password");
            return;
        }
        String code = Totp.newSecret().substring(0, 16);
        run(player, () -> PasswordHasher.matches(password, account.hash()) ? PasswordHasher.hash(code) : "", hash -> {
            if (hash.isEmpty()) {
                settings.send(player, "wrong-password");
            } else if (store.get(player.getName()) == account) {
                store.put(account.withSecurity(account.totp(), hash));
                settings.copy(player, "recovery-code", code);
            }
        });
    }

    public void recover(Player player, String code, String password) {
        Account account = store.get(player.getName());
        String ip = ip(player);
        if (account == null || account.recovery().isEmpty() || guard.lockedOut(ip)) {
            settings.send(player, guard.lockedOut(ip) ? "locked-out" : "no-recovery");
            return;
        }
        String problem = PasswordPolicy.problem(password, player.getName(), settings);
        if (problem != null) {
            settings.send(player, problem);
            return;
        }
        authenticate(player, () -> {
            if (!PasswordHasher.matches(code.toUpperCase(Locale.ROOT), account.recovery())) {
                guard.fail(ip);
                return "wrong-code";
            }
            String hash = PasswordHasher.hash(password);
            if (store.get(player.getName()) != account) return "busy";
            store.put(account.withSecurity("", "").loggedIn(player.getName(), ip, hash));
            return null;
        }, "password-changed");
    }

    private void run(Player player, Supplier<String> work, Consumer<String> done) {
        UUID id = player.getUniqueId();
        if (working.putIfAbsent(id, player) != null) {
            settings.send(player, "busy");
            return;
        }
        Pending before = pending.get(id);
        try {
            hashing.execute(() -> {
                String result;
                try {
                    result = work.get();
                } catch (RuntimeException e) {
                    working.remove(id);
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "Password check failed", e);
                    return;
                }
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    working.remove(id);
                    if (player.isOnline() && pending.get(id) == before) done.accept(result);
                });
            });
        } catch (RejectedExecutionException e) {
            working.remove(id);
            settings.send(player, "busy");
        }
    }

    public void shutdown() {
        hashing.shutdownNow();
        for (Player player : Bukkit.getOnlinePlayers()) unlock(player);
        pending.clear();
        premium.clear();
        passed.clear();
        newSecrets.clear();
        working.clear();
    }
}
