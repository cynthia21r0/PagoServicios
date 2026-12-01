package com.proyecto.servicios.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

@Slf4j
@Component
public class NipCryptoUtil {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final String FALLBACK_SECRET = "gestopago-default-nip-key-v1";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static volatile byte[] activeKey = derivarClave(FALLBACK_SECRET);

    @Autowired
    public NipCryptoUtil(@Value("${app.jwt.secret:}") String jwtSecret) {
        String base = (jwtSecret == null || jwtSecret.isBlank()) ? FALLBACK_SECRET : jwtSecret.trim();
        activeKey = derivarClave(base);
    }

    public static String cifrar(String nip) {
        if (nip == null || nip.isBlank()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(activeKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(nip.trim().getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[IV_LENGTH + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, IV_LENGTH);
            System.arraycopy(encrypted, 0, combined, IV_LENGTH, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            log.error("Error cifrando NIP transaccional: {}", ex.getMessage());
            return null;
        }
    }

    public static String descifrar(String cifrado) {
        if (cifrado == null || cifrado.isBlank()) {
            return null;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cifrado.trim());
            if (combined.length <= IV_LENGTH) {
                return null;
            }
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_LENGTH);
            byte[] encrypted = Arrays.copyOfRange(combined, IV_LENGTH, combined.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(activeKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(encrypted);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            log.warn("No se pudo descifrar NIP almacenado: {}", ex.getMessage());
            return null;
        }
    }

    private static byte[] derivarClave(String secreto) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return sha.digest(("NIP_CRYPTO_V1:" + secreto).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo inicializar la clave de cifrado para NIP", ex);
        }
    }
}
