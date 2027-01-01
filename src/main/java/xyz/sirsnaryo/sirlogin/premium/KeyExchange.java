package xyz.sirsnaryo.sirlogin.premium;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Random;
import javax.crypto.KeyAgreement;

/**
 * The 26.4 login key exchange (X25519 + HMAC-SHA256), which replaced RSA.
 * Checked against the vanilla 26.4 test vectors published with Velocity.
 */
final class KeyExchange {
    static final String SERVER_ID = "server";
    private static final byte[] PLUS = {'+'};

    record Keys(byte[] toClient, byte[] toClientIv, byte[] toServer, byte[] toServerIv,
                byte[] signature, String serverHash) {
        boolean verify(byte[] clientSignature) {
            return MessageDigest.isEqual(signature, clientSignature);
        }
    }

    private KeyExchange() {
    }

    static KeyPair generate() throws GeneralSecurityException {
        return KeyPairGenerator.getInstance("X25519").generateKeyPair();
    }

    static Keys derive(KeyPair server, long salt, byte[] clientPublic, String name, int protocol)
            throws GeneralSecurityException {
        PublicKey client = KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(clientPublic));
        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(server.getPrivate());
        agreement.doPhase(client, true);
        return derive(agreement.generateSecret(), salt, server.getPublic().getEncoded(), clientPublic, name,
                protocol);
    }

    static Keys derive(byte[] shared, long salt, byte[] serverPublic, byte[] clientPublic, String name,
                       int protocol) throws GeneralSecurityException {
        byte[] saltBytes = ByteBuffer.allocate(8).putLong(salt).array();
        byte[] fullSalt = ByteBuffer.allocate(32).putLong(salt).putLong(3195254534265565831L)
                .putLong(8302438179253405948L).putLong(6794457759077931664L).array();
        byte[] master = hmac(fullSalt, shared);
        String auth = "a=" + SERVER_ID + ";b=" + name;
        String connection = auth + ";protocol=" + protocol;

        byte[] signature = hmac(expand(master, "verify;" + auth, 32),
                ByteBuffer.allocate(4).putInt(protocol).array(), PLUS, saltBytes, PLUS,
                new byte[]{1}, PLUS, bytes(SERVER_ID), PLUS, serverPublic, PLUS, bytes(name), PLUS, clientPublic);
        byte[] hash = hmac(expand(master, "authenticate;" + auth, 32), serverPublic, PLUS, clientPublic);

        // Both IVs come from one java.util.Random seeded with the signature, as vanilla does.
        Random random = new Random(Arrays.hashCode(signature));
        byte[] toClientIv = new byte[16];
        byte[] toServerIv = new byte[16];
        random.nextBytes(toClientIv);
        random.nextBytes(toServerIv);

        return new Keys(expand(master, "a_to_b;" + connection, 16), toClientIv,
                expand(master, "b_to_a;" + connection, 16), toServerIv,
                signature, base32Hex(Arrays.copyOf(hash, 25)));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] expand(byte[] key, String info, int length) throws GeneralSecurityException {
        return Arrays.copyOf(hmac(key, bytes(info), new byte[]{1}), length);
    }

    private static byte[] hmac(byte[] key, byte[]... parts) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        for (byte[] part : parts) mac.update(part);
        return mac.doFinal();
    }

    private static String base32Hex(byte[] data) {
        String alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUV";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i + 5 <= data.length; i += 5) {
            long bits = 0;
            for (int j = 0; j < 5; j++) bits = bits << 8 | data[i + j] & 0xFF;
            for (int shift = 35; shift >= 0; shift -= 5) out.append(alphabet.charAt((int) (bits >> shift & 31)));
        }
        return out.toString();
    }
}
