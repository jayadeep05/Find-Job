package com.rajesh.emailsystem.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts SMTP passwords at rest using AES-256-GCM.
 * Legacy plaintext rows are still read cleanly and re-encrypted on the next save.
 */
@Converter
public class SmtpPasswordEncryptor implements AttributeConverter<String, String> {

    private static final Logger log = LoggerFactory.getLogger(SmtpPasswordEncryptor.class);
    private static final String PREFIX = "enc:v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile byte[] activeKey;

    public static void configureKey(byte[] keyBytes) {
        if (keyBytes == null || keyBytes.length != 32) {
            throw new IllegalArgumentException("SMTP encryption key must be 32 bytes (256-bit AES).");
        }
        activeKey = keyBytes.clone();
    }

    public static void configureFromEnvOrFile(String configuredKey, String keyFilePath) {
        if (configuredKey != null && !configuredKey.isBlank()) {
            activeKey = deriveAes256Key(configuredKey.trim());
            log.info("SMTP password encryption initialized from SMTP_ENCRYPTION_KEY.");
            return;
        }
        Path path = Paths.get(keyFilePath != null && !keyFilePath.isBlank() ? keyFilePath : "./data/.smtp.key")
                .toAbsolutePath().normalize();
        try {
            if (Files.exists(path)) {
                String encoded = Files.readString(path, StandardCharsets.UTF_8).trim();
                byte[] decoded = Base64.getDecoder().decode(encoded);
                if (decoded.length == 32) {
                    activeKey = decoded;
                    log.info("SMTP password encryption loaded local key file.");
                    return;
                }
            }
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            byte[] generated = new byte[32];
            RANDOM.nextBytes(generated);
            Files.writeString(path, Base64.getEncoder().encodeToString(generated), StandardCharsets.UTF_8);
            activeKey = generated;
            log.info("Generated local AES-256 key file for SMTP password encryption.");
        } catch (Exception ex) {
            byte[] ephemeral = new byte[32];
            RANDOM.nextBytes(ephemeral);
            activeKey = ephemeral;
            log.warn("Could not persist SMTP key file ({}); using ephemeral key for this session. Set SMTP_ENCRYPTION_KEY in production.",
                    ex.getMessage());
        }
    }

    private static byte[] deriveAes256Key(String secret) {
        try {
            byte[] raw = Base64.getDecoder().decode(secret);
            if (raw.length == 32) {
                return raw;
            }
        } catch (IllegalArgumentException ignored) {
            // Treat non-Base64 values as a passphrase and hash to 32 bytes.
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to derive AES-256 key", ex);
        }
    }

    private byte[] getOrInitKey() {
        byte[] key = activeKey;
        if (key == null) {
            synchronized (SmtpPasswordEncryptor.class) {
                if (activeKey == null) {
                    configureFromEnvOrFile(System.getenv("SMTP_ENCRYPTION_KEY"), "./data/.smtp.key");
                }
                key = activeKey;
            }
        }
        return key;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isBlank()) {
            return "";
        }
        if (attribute.startsWith(PREFIX)) {
            return attribute;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(getOrInitKey(), "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(attribute.getBytes(StandardCharsets.UTF_8));
            return PREFIX
                    + Base64.getEncoder().encodeToString(iv)
                    + ":"
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to encrypt SMTP password", ex);
        }
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return "";
        }
        if (!dbData.startsWith(PREFIX)) {
            // Legacy plaintext row — keep readable until the next save encrypts it.
            return dbData;
        }
        try {
            String remainder = dbData.substring(PREFIX.length());
            String[] parts = remainder.split(":", 2);
            if (parts.length != 2) {
                throw new IllegalStateException("Malformed encrypted SMTP password format.");
            }
            byte[] iv = Base64.getDecoder().decode(parts[0]);
            byte[] cipherBytes = Base64.getDecoder().decode(parts[1]);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(getOrInitKey(), "AES"), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            log.error("Failed to decrypt stored SMTP password (check SMTP_ENCRYPTION_KEY or key file): {}", ex.getMessage());
            return "";
        }
    }

    @Component
    static class Initializer {
        Initializer(
                @Value("${app.security.smtp-encryption-key:}") String configuredKey,
                @Value("${app.security.smtp-key-file:./data/.smtp.key}") String keyFilePath) {
            SmtpPasswordEncryptor.configureFromEnvOrFile(configuredKey, keyFilePath);
        }
    }
}
