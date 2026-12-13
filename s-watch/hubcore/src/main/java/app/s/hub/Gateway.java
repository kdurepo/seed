package app.s.hub;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Phone ↔ PC link on the local network. Each line is base64(nonce[12] | AES-256-GCM(ciphertext+tag)).
 * The key is PBKDF2-HMAC-SHA256(pairing code, "s-hub-gateway-v1", 120000) so only a PC that knows
 * the code shown on the phone can read or forge messages. The PC side (Go) implements the same format.
 */
public final class Gateway {
    public static final int PORT = 47800;
    static final byte[] SALT = "s-hub-gateway-v1".getBytes(StandardCharsets.UTF_8);
    static final SecureRandom RNG = new SecureRandom();
    final SecretKeySpec key;

    public Gateway(String code) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(normalize(code).toCharArray(), SALT, 120000, 256);
        key = new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
    }

    public static String normalize(String code) { return code.replaceAll("[^A-Za-z0-9]", "").toUpperCase(java.util.Locale.ROOT); }

    /** 12 characters from an unambiguous alphabet, shown as XXXX-XXXX-XXXX (≈60 bits). */
    public static String newCode() {
        String a = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) { if (i > 0 && i % 4 == 0) b.append('-'); b.append(a.charAt(RNG.nextInt(a.length()))); }
        return b.toString();
    }

    public String seal(String plain) throws Exception {
        byte[] nonce = new byte[12];
        RNG.nextBytes(nonce);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
        byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[12 + ct.length];
        System.arraycopy(nonce, 0, out, 0, 12);
        System.arraycopy(ct, 0, out, 12, ct.length);
        return Base64.getEncoder().encodeToString(out);
    }

    public String open(String line) throws Exception {
        byte[] in = Base64.getDecoder().decode(line.trim());
        if (in.length < 28) throw new SecurityException("short frame");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, in, 0, 12));
        return new String(c.doFinal(in, 12, in.length - 12), StandardCharsets.UTF_8);
    }
}
