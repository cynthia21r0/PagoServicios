package com.proyecto.servicios.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

public final class GoogleAuthenticatorUtil {

    private static final String ALGORITHM = "HmacSHA1";
    private static final int TIME_STEP_SECONDS = 30;
    private static final int DIGITS = 6;
    private static final String BASE32_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private GoogleAuthenticatorUtil() {
        throw new UnsupportedOperationException();
    }

    public static String generarClaveSecreta() {
        byte[] bytes = new byte[10];
        SECURE_RANDOM.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    public static String generarOtpAuthUrl(String cuenta, String claveSecreta, String emisor) {
        return String.format("otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=SHA1&digits=%d&period=%d",
                emisor, cuenta, claveSecreta, emisor, DIGITS, TIME_STEP_SECONDS);
    }

    public static boolean validarCodigo(String claveSecreta, String codigoIngresado) {
        if (claveSecreta == null || codigoIngresado == null || codigoIngresado.trim().length() != DIGITS) {
            return false;
        }

        try {
            int code = Integer.parseInt(codigoIngresado.trim());
            long currentWindow = System.currentTimeMillis() / 1000L / TIME_STEP_SECONDS;

            for (int i = -1; i <= 1; i++) {
                long hash = calculateCode(decodeBase32(claveSecreta), currentWindow + i);
                if (hash == code) {
                    return true;
                }
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    @SuppressWarnings("java:S4790")
    private static int calculateCode(byte[] key, long time) throws GeneralSecurityException {
        byte[] data = ByteBuffer.allocate(8).putLong(time).array();
        SecretKeySpec signKey = new SecretKeySpec(key, ALGORITHM);
        Mac mac = Mac.getInstance(ALGORITHM);
        mac.init(signKey);
        byte[] hash = mac.doFinal(data);

        int offset = hash[hash.length - 1] & 0xF;
        long truncatedHash = 0;
        for (int i = 0; i < 4; ++i) {
            truncatedHash <<= 8;
            truncatedHash |= (hash[offset + i] & 0xFF);
        }
        truncatedHash &= 0x7FFFFFFF;
        truncatedHash %= (long) Math.pow(10, DIGITS);

        return (int) truncatedHash;
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                int index = (buffer >> (bitsLeft - 5)) & 0x1F;
                bitsLeft -= 5;
                sb.append(BASE32_CHARS.charAt(index));
            }
        }
        if (bitsLeft > 0) {
            int index = (buffer << (5 - bitsLeft)) & 0x1F;
            sb.append(BASE32_CHARS.charAt(index));
        }
        return sb.toString();
    }

    private static byte[] decodeBase32(String base32) {
        String clean = base32.toUpperCase().replaceAll("[^A-Z2-7]", "");
        byte[] result = new byte[clean.length() * 5 / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int count = 0;
        for (char c : clean.toCharArray()) {
            int val = BASE32_CHARS.indexOf(c);
            if (val < 0) continue;
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                result[count++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return Arrays.copyOf(result, count);
    }
}
