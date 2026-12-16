package com.rajesh.emailsystem;

import com.rajesh.emailsystem.security.SmtpPasswordEncryptor;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.*;

class SmtpPasswordEncryptorTest {

    @Test
    void encryptsWithRandomIvAndDecryptsRoundTripAndLegacyPlaintext() throws Exception {
        byte[] key = MessageDigest.getInstance("SHA-256")
                .digest("unit-test-encryption-key-2026".getBytes(StandardCharsets.UTF_8));
        SmtpPasswordEncryptor.configureKey(key);
        SmtpPasswordEncryptor encryptor = new SmtpPasswordEncryptor();

        String plain = "abcd efgh ijkl mnop";
        String enc1 = encryptor.convertToDatabaseColumn(plain);
        String enc2 = encryptor.convertToDatabaseColumn(plain);

        assertTrue(enc1.startsWith("enc:v1:"));
        assertTrue(enc2.startsWith("enc:v1:"));
        assertNotEquals(enc1, enc2, "Each encryption should use a fresh random IV");
        assertFalse(enc1.contains("abcd"));

        assertEquals(plain, encryptor.convertToEntityAttribute(enc1));
        assertEquals(plain, encryptor.convertToEntityAttribute(enc2));
        // Idempotent when already encrypted
        assertEquals(enc1, encryptor.convertToDatabaseColumn(enc1));
        // Legacy plaintext rows remain readable
        assertEquals("legacy-plain-secret", encryptor.convertToEntityAttribute("legacy-plain-secret"));
        // Empty / null handling
        assertEquals("", encryptor.convertToDatabaseColumn(null));
        assertEquals("", encryptor.convertToDatabaseColumn(""));
        assertEquals("", encryptor.convertToEntityAttribute(null));
    }
}
