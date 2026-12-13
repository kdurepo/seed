package app.s.hub.seed;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** hash.js crypto: HKDF-SHA256 key derivation and AES-256-GCM boxes {iv hex, tag hex, data base64}. */
public final class Crypt {
    private Crypt() {}
    private static final SecureRandom RNG = new SecureRandom();

    public static String secret() { byte[] b = new byte[32]; RNG.nextBytes(b); return Js.hex(b); }

    static byte[] hmac(byte[] key, byte[] data) throws Exception { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return m.doFinal(data); }

    /** derive(master, owner) = HKDF-SHA256(ikm = master bytes, salt = owner, info = "seed-memory-v1", 32 bytes) */
    public static byte[] derive(String masterHex, String owner) {
        try {
            byte[] prk = hmac(owner.getBytes(StandardCharsets.UTF_8), Js.unhex(masterHex));
            byte[] info = "seed-memory-v1".getBytes(StandardCharsets.UTF_8);
            byte[] t = hmac(prk, concat(info, new byte[]{1})); // T(1) = HMAC(PRK, info || 0x01)
            return Arrays.copyOf(t, 32);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static byte[] concat(byte[] a, byte[] b) { byte[] c = Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, c, a.length, b.length); return c; }

    public static JSONObject seal(byte[] key, Object value, String aad) {
        try {
            byte[] iv = new byte[12]; RNG.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            byte[] out = c.doFinal(Js.canonical(value).getBytes(StandardCharsets.UTF_8));
            byte[] data = Arrays.copyOf(out, out.length - 16), tag = Arrays.copyOfRange(out, out.length - 16, out.length);
            return new JSONObject().put("iv", Js.hex(iv)).put("tag", Js.hex(tag)).put("data", Base64.getEncoder().encodeToString(data));
        } catch (IllegalArgumentException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** Opens a box; returns the parsed JSON text (object, array or primitive). Throws on a wrong key, AAD or tampering. */
    public static Object open(byte[] key, JSONObject box, String aad) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, Js.unhex(box.getString("iv"))));
            c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            byte[] plain = c.doFinal(concat(Base64.getDecoder().decode(box.getString("data")), Js.unhex(box.getString("tag"))));
            return new org.json.JSONTokener(new String(plain, StandardCharsets.UTF_8)).nextValue();
        } catch (Exception e) { throw new IllegalStateException("Unsupported state or unable to authenticate data"); }
    }
}
