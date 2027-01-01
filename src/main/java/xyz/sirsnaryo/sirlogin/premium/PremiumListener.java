package xyz.sirsnaryo.sirlogin.premium;

import xyz.sirsnaryo.sirlogin.storage.AccountStore;
import xyz.sirsnaryo.sirlogin.storage.Account;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerApplyOptions;
import com.github.retrooper.packetevents.PacketEvents;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.crypto.SignatureData;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientEncryptionResponse;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientLoginStart;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerEncryptionRequest;
import io.netty.channel.Channel;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.sirsnaryo.sirlogin.auth.AuthService;
import xyz.sirsnaryo.sirlogin.config.Settings;

import javax.crypto.Cipher;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class PremiumListener implements PacketListener {
    private record Login(User user, Channel channel, ClientVersion version, String name,
                         SignatureData signature, UUID uuid) {
    }

    private record Challenge(Login login, byte[] token) {
    }

    private final JavaPlugin plugin;
    private final Settings settings;
    private final AuthService auth;
    private final KeyPair keys;
    private final SecureRandom random = new SecureRandom();
    private final Map<Channel, Challenge> challenges = new ConcurrentHashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ThreadPoolExecutor lookups = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100));
    private record Exchange(Login login, KeyPair keys, long salt) {
    }

    private final AccountStore store;
    private final Map<Channel, Exchange> exchanges = new ConcurrentHashMap<>();
    private final Map<Channel, Runnable> switching = new ConcurrentHashMap<>();
    private PacketListenerCommon registration;

    private PremiumListener(JavaPlugin plugin, Settings settings, AuthService auth,
                            AccountStore store) throws GeneralSecurityException {
        this.store = store;
        this.plugin = plugin;
        this.settings = settings;
        this.auth = auth;
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        keys = generator.generateKeyPair();
    }

    public static PremiumListener start(JavaPlugin plugin, Settings settings, AuthService auth,
                                        AccountStore store) {
        try {
            PremiumListener listener = new PremiumListener(plugin, settings, auth, store);
            listener.registration = PacketEvents.getAPI().getEventManager()
                    .registerListener(listener, PacketListenerPriority.LOWEST);
            return listener;
        } catch (GeneralSecurityException e) {
            plugin.getLogger().log(Level.SEVERE, "Premium autologin could not start", e);
            return null;
        }
    }

    public void stop() {
        PacketEvents.getAPI().getEventManager().unregisterListener(registration);
        lookups.shutdownNow();
        challenges.keySet().forEach(Channel::close);
        challenges.clear();
        exchanges.keySet().forEach(Channel::close);
        exchanges.clear();
        switching.keySet().forEach(Channel::close);
        switching.clear();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Login.Client.LOGIN_START) {
            loginStart(event);
        } else if (event.getPacketType() == PacketType.Login.Client.ENCRYPTION_RESPONSE) {
            response(event);
        } else if (event.getPacketType() == PacketType.Login.Client.OPTIONS_APPLIED) {
            Runnable next = switching.remove((Channel) event.getUser().getChannel());
            if (next != null) {
                event.setCancelled(true);
                next.run();
            }
        }
    }

    private void loginStart(PacketReceiveEvent event) {
        WrapperLoginClientLoginStart packet = new WrapperLoginClientLoginStart(event);
        String name = packet.getUsername();
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return;
        User user = event.getUser();
        Login login = new Login(user, (Channel) user.getChannel(), user.getClientVersion(), name,
                packet.getSignatureData().orElse(null), packet.getPlayerUUID().orElse(null));
        event.setCancelled(true);
        submit(login.channel(), () -> {
            if (auth.optIn()) {
                if (!store.refresh(name)) {
                    login.channel().close();
                    return;
                }
                Account account = store.get(name);
                if (account == null || !account.premium()) {
                    login.channel().eventLoop().execute(() -> resume(login));
                    return;
                }
            }
            Boolean premium = Mojang.exists(name);
            login.channel().eventLoop().execute(() -> {
                if (!login.channel().isActive()) return;
                if (premium == null && settings.config().getBoolean("premium.kick-if-mojang-unreachable", true)) {
                    login.channel().close();
                } else if (premium == null || !premium) {
                    resume(login);
                } else {
                    challenge(login);
                }
            });
        });
    }

    /** 26.4 and later: protocol 778 */
    private static boolean keyExchange(Login login) {
        return login.version().getProtocolVersion() >= 778;
    }

    private void challenge(Login login) {
        if (keyExchange(login)) {
            try {
                Exchange exchange = new Exchange(login, KeyExchange.generate(), random.nextLong());
                exchanges.put(login.channel(), exchange);
                login.channel().closeFuture().addListener(future -> {
                    exchanges.remove(login.channel());
                    switching.remove(login.channel());
                });
                login.user().sendPacket(new WrapperLoginServerEncryptionRequest(exchange.salt(),
                        KeyExchange.SERVER_ID, exchange.keys().getPublic().getEncoded(), true));
            } catch (GeneralSecurityException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not start the key exchange", e);
                login.channel().close();
            }
            return;
        }
        byte[] token = new byte[4];
        random.nextBytes(token);
        challenges.put(login.channel(), new Challenge(login, token));
        login.channel().closeFuture().addListener(future -> challenges.remove(login.channel()));
        login.user().sendPacket(new WrapperLoginServerEncryptionRequest("", keys.getPublic(), token));
    }

    private void response(PacketReceiveEvent event) {
        Channel channel = (Channel) event.getUser().getChannel();
        Exchange exchange = exchanges.remove(channel);
        if (exchange != null) {
            keyResponse(event, channel, exchange);
            return;
        }
        Challenge challenge = challenges.remove(channel);
        if (challenge == null) return;
        event.setCancelled(true);
        WrapperLoginClientEncryptionResponse packet = new WrapperLoginClientEncryptionResponse(event);
        try {
            byte[] secret = decrypt(packet.getEncryptedSharedSecret());
            byte[] token = decrypt(packet.getEncryptedVerifyToken().orElseThrow(
                    () -> new GeneralSecurityException("no verify token")));
            if (!MessageDigest.isEqual(token, challenge.token())) {
                channel.close();
                return;
            }
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(secret);
            sha1.update(keys.getPublic().getEncoded());
            String serverHash = new BigInteger(sha1.digest()).toString(16);
            Encryption.install(channel, secret);
            join(challenge.login(), serverHash, () -> resume(challenge.login()));
        } catch (GeneralSecurityException e) {
            plugin.getLogger().log(Level.WARNING, "Bad encryption response from " + challenge.login().name(), e);
            channel.close();
        }
    }

    private void keyResponse(PacketReceiveEvent event, Channel channel, Exchange exchange) {
        event.setCancelled(true);
        Login login = exchange.login();
        try {
            WrapperLoginClientEncryptionResponse packet = new WrapperLoginClientEncryptionResponse(event);
            KeyExchange.Keys keys = KeyExchange.derive(exchange.keys(), exchange.salt(), packet.getClientKeyBytes(),
                    login.name(), login.version().getProtocolVersion());
            if (!keys.verify(packet.getSignature())) {
                channel.close();
                return;
            }
            // Ask Mojang first, then switch encryption on once the client says it did the same.
            join(login, keys.serverHash(), () -> {
                switching.put(channel, () -> {
                    try {
                        Encryption.install(channel, keys.toServer(), keys.toServerIv(), keys.toClient(),
                                keys.toClientIv());
                        resume(login);
                    } catch (GeneralSecurityException e) {
                        plugin.getLogger().log(Level.WARNING, "Could not encrypt " + login.name(), e);
                        channel.close();
                    }
                });
                login.user().sendPacket(new WrapperLoginServerApplyOptions(
                        WrapperLoginServerApplyOptions.FLAG_ENCRYPTION));
            });
        } catch (GeneralSecurityException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Bad key exchange from " + login.name(), e);
            channel.close();
        }
    }

    private void join(Login login, String serverHash, Runnable verified) {
        Channel channel = login.channel();
        submit(channel, () -> {
            HttpResponse<String> answer = ask("https://sessionserver.mojang.com/session/minecraft/hasJoined?username="
                    + login.name() + "&serverId=" + serverHash, 204);
            channel.eventLoop().execute(() -> {
                if (answer != null && answer.statusCode() == 200 && channel.isActive()
                        && channel.remoteAddress() instanceof InetSocketAddress address) {
                    try {
                        auth.markPremium(login.name(), proof(address, answer.body()));
                        verified.run();
                        return;
                    } catch (RuntimeException e) {
                        plugin.getLogger().log(Level.WARNING, "Unreadable Mojang profile for " + login.name(), e);
                    }
                }
                channel.close();
            });
        });
    }

    private static AuthService.Premium proof(InetSocketAddress address, String body) {
        JsonObject profile = JsonParser.parseString(body).getAsJsonObject();
        UUID id = UUID.fromString(profile.get("id").getAsString()
                .replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
        String textures = null;
        String signature = null;
        for (var element : profile.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if (!property.get("name").getAsString().equals("textures")) continue;
            textures = property.get("value").getAsString();
            signature = property.has("signature") ? property.get("signature").getAsString() : null;
        }
        return new AuthService.Premium(address, id, textures, signature, System.currentTimeMillis());
    }

    private void resume(Login login) {
        login.user().receivePacketSilently(new WrapperLoginClientLoginStart(
                login.version(), login.name(), login.signature(), login.uuid()));
    }

    private byte[] decrypt(byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, keys.getPrivate());
        return cipher.doFinal(data);
    }

    private void submit(Channel channel, Runnable work) {
        try {
            lookups.execute(work);
        } catch (RejectedExecutionException e) {
            channel.close();
        }
    }

    private HttpResponse<String> ask(String url, int... notFound) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) return response;
            for (int code : notFound) {
                if (response.statusCode() == code) return response;
            }
            plugin.getLogger().warning("Mojang answered HTTP " + response.statusCode());
        } catch (IOException e) {
            plugin.getLogger().warning("Mojang unreachable: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }
}
