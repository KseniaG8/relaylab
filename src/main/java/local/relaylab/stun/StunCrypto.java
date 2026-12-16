package local.relaylab.stun;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;

public final class StunCrypto {

    public static byte[] hmacSha1(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            return mac.doFinal(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] integrity(byte[] messageWithZeroIntegrity, String password) {
        return hmacSha1(password.getBytes(java.nio.charset.StandardCharsets.UTF_8), messageWithZeroIntegrity);
    }

    public static int fingerprint(byte[] messageWithZeroFingerprint) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(messageWithZeroFingerprint, 0, messageWithZeroFingerprint.length);
        return (int) (crc.getValue() ^ 0x5354554E);
    }

    public static byte[] sha1(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}