package com.rajesh.emailsystem.security;

import com.rajesh.emailsystem.model.AppUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;

@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    private static final String HMAC_ALG = "HmacSHA256";
    private final byte[] secretBytes;
    private final long tokenTtlHours;

    public TokenService(
            @Value("${app.auth.token-secret:}") String secret,
            @Value("${app.auth.token-ttl-hours:168}") long tokenTtlHours) {
        if (secret == null || secret.isBlank()) {
            byte[] generated = new byte[32];
            new SecureRandom().nextBytes(generated);
            this.secretBytes = generated;
            log.warn("AUTH_TOKEN_SECRET is not configured; generated an ephemeral signing key. Sessions will reset on restart.");
        } else {
            this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        }
        this.tokenTtlHours = Math.max(1, tokenTtlHours);
    }

    public String issueToken(AppUser user) {
        long expEpochSec = Instant.now().plus(tokenTtlHours, ChronoUnit.HOURS).getEpochSecond();
        String pwdTag = computePasswordTag(user.getPasswordHash());
        String payload = user.getId() + ":" + user.getUsername() + ":" + expEpochSec + ":" + pwdTag;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String sig = sign(encodedPayload);
        return encodedPayload + "." + sig;
    }

    public Optional<TokenClaims> verifyToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 2) {
            return Optional.empty();
        }
        String encodedPayload = parts[0];
        String expectedSig = sign(encodedPayload);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
            String[] fields = decoded.split(":", -1);
            if (fields.length != 3 && fields.length != 4) {
                return Optional.empty();
            }
            long userId = Long.parseLong(fields[0]);
            String username = fields[1];
            long expEpochSec = Long.parseLong(fields[2]);
            String pwdTag = fields.length == 4 ? fields[3] : "";
            if (Instant.now().getEpochSecond() > expEpochSec) {
                return Optional.empty();
            }
            return Optional.of(new TokenClaims(userId, username, expEpochSec, pwdTag));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    public boolean matchesPasswordVersion(TokenClaims claims, AppUser user) {
        if (claims == null || user == null) {
            return false;
        }
        if (claims.passwordTag() == null || claims.passwordTag().isBlank()) {
            return false;
        }
        String expected = computePasswordTag(user.getPasswordHash());
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                claims.passwordTag().getBytes(StandardCharsets.UTF_8));
    }

    private String computePasswordTag(String passwordHash) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((passwordHash != null ? passwordHash : "").getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, 12);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not compute password tag", ex);
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALG));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not sign auth token", ex);
        }
    }

    public record TokenClaims(long userId, String username, long expiresAtEpochSec, String passwordTag) {
    }
}
