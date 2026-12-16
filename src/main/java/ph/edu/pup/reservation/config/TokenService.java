package ph.edu.pup.reservation.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ph.edu.pup.reservation.entity.User;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

@Service
public class TokenService {

    private final byte[] secretKey;
    private static final long EXPIRATION_MS = 12 * 60 * 60 * 1000L; // 12 hours

    public TokenService(@Value("${app.security.token-secret:PUP-SanPedro-INTE201-Reservation-Secret-Key-2026}") String secret) {
        this.secretKey = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String generateToken(User user) {
        long expiresAt = System.currentTimeMillis() + EXPIRATION_MS;
        String payload = user.getId() + "|" + user.getEmail() + "|" + user.getRole().name() + "|" + expiresAt;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = sign(encodedPayload);
        return encodedPayload + "." + signature;
    }

    public Long validateAndExtractUserId(String token) {
        if (token == null || !token.contains(".")) return null;
        String[] parts = token.split("\\.");
        if (parts.length != 2) return null;

        String encodedPayload = parts[0];
        String providedSig = parts[1];
        String expectedSig = sign(encodedPayload);

        // Constant-time comparison to prevent signature timing attacks
        if (!MessageDigest.isEqual(providedSig.getBytes(StandardCharsets.UTF_8), expectedSig.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }

        try {
            String decoded = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
            String[] fields = decoded.split("\\|");
            if (fields.length != 4) return null;

            long expiresAt = Long.parseLong(fields[3]);
            if (System.currentTimeMillis() > expiresAt) {
                return null; // Token expired
            }
            return Long.parseLong(fields[0]);
        } catch (Exception e) {
            return null;
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign authentication token", e);
        }
    }
}