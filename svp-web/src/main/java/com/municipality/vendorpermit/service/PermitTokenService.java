package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.svp.util.Db;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generates and verifies stable, unpredictable per-permit QR verification tokens.
 * Only the SHA-256 hash of each token is stored in {@code permit.verification_token_hash}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class PermitTokenService {

    private final byte[] hmacSecret;

    public PermitTokenService(@Value("${app.permit-token-secret:}") String configuredSecret) {
        if (configuredSecret != null && !configuredSecret.isBlank()) {
            this.hmacSecret = sha256Bytes(configuredSecret.getBytes(StandardCharsets.UTF_8));
        } else {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            this.hmacSecret = random;
        }
    }

    /**
     * Returns the stable verification token for {@code permitId}, creating and storing its
     * SHA-256 hash in {@code permit.verification_token_hash} if not yet issued.
     */
    public String ensureTokenForPermit(long permitId) throws SQLException {
        try (Connection c = Db.get()) {
            String selectSql = """
                    SELECT permit_id, verification_token_hash, token_issued_at
                    FROM permit
                    WHERE permit_id = ?
                    """;
            String existingHash = null;
            LocalDateTime existingIssuedAt = null;
            try (PreparedStatement ps = c.prepareStatement(selectSql)) {
                ps.setLong(1, permitId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new ResourceNotFoundException("Permit not found: " + permitId);
                    }
                    existingHash = rs.getString("verification_token_hash");
                    Timestamp ts = rs.getTimestamp("token_issued_at");
                    if (ts != null) {
                        existingIssuedAt = ts.toLocalDateTime();
                    }
                }
            }

            if (existingHash != null && existingIssuedAt != null) {
                String candidate = deriveToken(permitId, existingIssuedAt);
                if (constantTimeEquals(sha256Hex(candidate), existingHash)) {
                    return candidate;
                }
            }

            LocalDateTime now = LocalDateTime.now().withNano(0);
            String token = deriveToken(permitId, now);
            String hash = sha256Hex(token);

            String updateSql = """
                    UPDATE permit
                    SET verification_token_hash = ?, token_issued_at = ?
                    WHERE permit_id = ? AND verification_token_hash IS NULL
                    """;
            try (PreparedStatement ps = c.prepareStatement(updateSql)) {
                ps.setString(1, hash);
                ps.setTimestamp(2, Timestamp.valueOf(now));
                ps.setLong(3, permitId);
                int updated = ps.executeUpdate();
                if (updated == 1) {
                    return token;
                }
            }

            // Concurrent issuance won the race: re-read winning timestamp
            try (PreparedStatement ps = c.prepareStatement(selectSql)) {
                ps.setLong(1, permitId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Timestamp ts = rs.getTimestamp("token_issued_at");
                        String dbHash = rs.getString("verification_token_hash");
                        if (ts != null && dbHash != null) {
                            String winner = deriveToken(permitId, ts.toLocalDateTime());
                            if (constantTimeEquals(sha256Hex(winner), dbHash)) {
                                return winner;
                            }
                        }
                    }
                }
            }
            return token;
        }
    }

    public String sha256Hex(String rawToken) {
        return HexFormat.of().formatHex(sha256Bytes(rawToken.getBytes(StandardCharsets.UTF_8)));
    }

    public boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }

    public boolean isValidTokenFormat(String token) {
        return token != null && token.length() >= 32 && token.length() <= 128
                && token.matches("^[A-Za-z0-9_-]+$");
    }

    private String deriveToken(long permitId, LocalDateTime issuedAt) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacSecret, "HmacSHA256"));
            String payload = permitId + ":" + issuedAt.toString();
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to derive permit verification token.", ex);
        }
    }

    private static byte[] sha256Bytes(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable.", ex);
        }
    }
}
