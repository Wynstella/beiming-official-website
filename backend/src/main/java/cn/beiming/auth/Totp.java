package cn.beiming.auth;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;

/**
 * RFC 6238 TOTP（HMAC-SHA1、6 位、30 秒步长）。
 *
 * <p>不引第三方依赖：算法本身只有三十行，引一个库反而多一条升级链。
 * Base32 也只实现解码/编码两件事，不引入 Apache Commons Codec。
 */
final class Totp {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();
    static final int STEP_SECONDS = 30;

    private Totp() {
    }

    /** 20 字节随机密钥，Base32 无填充。 */
    static String newSecret() {
        byte[] bytes = new byte[20];
        RANDOM.nextBytes(bytes);
        return base32Encode(bytes);
    }

    static String code(String secret, long epochSecond) {
        long counter = Math.floorDiv(epochSecond, STEP_SECONDS);
        byte[] hash = hmac(secret, counter);
        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);
        return String.format("%06d", binary % 1_000_000);
    }

    /** 容忍前后各一个步长，吸收客户端时钟误差。 */
    static boolean verify(String secret, String code, long epochSecond) {
        if (code == null || !code.matches("\\d{6}")) return false;
        for (long offset = -1; offset <= 1; offset++) {
            if (code.equals(code(secret, epochSecond + offset * STEP_SECONDS))) return true;
        }
        return false;
    }

    static String otpauthUri(String secret, String account) {
        String label = "beiming:" + (account == null ? "account" : account);
        return "otpauth://totp/" + label + "?secret=" + secret
                + "&issuer=" + "beiming" + "&algorithm=SHA1&digits=6&period=" + STEP_SECONDS;
    }

    private static byte[] hmac(String secret, long counter) {
        try {
            byte[] key = base32Decode(secret);
            byte[] message = new byte[8];
            for (int i = 7; i >= 0; i--) {
                message[i] = (byte) (counter & 0xFF);
                counter >>>= 8;
            }
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            return mac.doFinal(message);
        } catch (Exception exception) {
            throw new IllegalStateException("totp failure", exception);
        }
    }

    static String base32Encode(byte[] data) {
        StringBuilder out = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                out.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            out.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return out.toString();
    }

    static byte[] base32Decode(String encoded) {
        String normalized = encoded.replace("=", "").replace(" ", "").toUpperCase(java.util.Locale.ROOT);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bitsLeft = 0;
        for (char c : normalized.toCharArray()) {
            int value = BASE32_ALPHABET.indexOf(c);
            if (value < 0) continue;
            buffer = (buffer << 5) | value;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out.write((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return out.toByteArray();
    }
}
