package vn.shop.perfume.payment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC cho chữ ký cổng thanh toán. So sánh hằng thời gian để tránh timing attack. */
final class Signatures {
    private Signatures() {}

    static String hmacSha256(String key, String data) { return hmac("HmacSHA256", key, data); }

    static String hmacSha512(String key, String data) { return hmac("HmacSHA512", key, data); }

    static boolean equalsHex(String expected, String actual) {
        if (expected == null || actual == null) return false;
        return MessageDigest.isEqual(expected.toLowerCase().getBytes(StandardCharsets.US_ASCII),
                actual.toLowerCase().getBytes(StandardCharsets.US_ASCII));
    }

    private static String hmac(String alg, String key, String data) {
        try {
            Mac mac = Mac.getInstance(alg);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), alg));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không tạo được chữ ký " + alg, e);
        }
    }
}
