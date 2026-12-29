package com.yggdrasil.labs.mybatis.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.util.StringUtils;

/**
 * 字段加解密工具（AES-GCM）。
 *
 * <p>采用 {@code AES/GCM/NoPadding} 与随机 12 字节 IV（128 位认证标签），支持两种密文格式：
 *
 * <ul>
 *   <li>v1 兼容格式：{@code Base64(IV(12 bytes) || CIPHERTEXT)}
 *   <li>v2 应用级 AAD 格式：{@code "v2:" + Base64(IV(12 bytes) || CIPHERTEXT)}，AAD 绑定为 {@code
 *       "mimir-boot:v2:application:<context>"}
 * </ul>
 *
 * <p>加解密支持 128/192/256 位 Base64 AES 密钥。
 */
public class CryptoUtils {

    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_SIZE = 128;
    private static final int GCM_IV_LENGTH = 12; // 96 bits per NIST recommendation
    private static final int GCM_TAG_LENGTH = 128; // in bits
    private static final String V2_PREFIX = "v2:";
    private static final String V2_AAD_PREFIX = "mimir-boot:v2:application:";
    private static final String INVALID_KEY_MESSAGE = "Invalid Base64 AES key";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private CryptoUtils() {
        throw new IllegalStateException("Utility class");
    }

    /** 生成随机的 128 位 Base64 AES 密钥。 */
    public static String generateKey() {
        try {
            KeyGenerator keyGenerator = KeyGenerator.getInstance(ALGORITHM);
            keyGenerator.init(KEY_SIZE, new SecureRandom());
            SecretKey secretKey = keyGenerator.generateKey();
            return Base64.getEncoder().encodeToString(secretKey.getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate key", e);
        }
    }

    /** 按兼容的 v1 格式加密文本，空值原样返回。 */
    public static String encrypt(String plaintext, String key) {
        if (plaintext == null || plaintext.isEmpty()) return plaintext;
        try {
            SecretKeySpec secretKey = keySpec(key);
            byte[] iv = new byte[GCM_IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, gcmSpec);
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] output = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, output, 0, iv.length);
            System.arraycopy(ciphertext, 0, output, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(output);
        } catch (Exception e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    /** 读取兼容的 v1 密文，空值原样返回。 */
    public static String decrypt(String ciphertext, String key) {
        if (ciphertext == null || ciphertext.isEmpty()) return ciphertext;
        try {
            SecretKeySpec secretKey = keySpec(key);
            byte[] input = Base64.getDecoder().decode(ciphertext);
            if (input.length < GCM_IV_LENGTH + 1) {
                throw new IllegalArgumentException("Invalid ciphertext");
            }
            byte[] iv = new byte[GCM_IV_LENGTH];
            byte[] actualCiphertext = new byte[input.length - GCM_IV_LENGTH];
            System.arraycopy(input, 0, iv, 0, GCM_IV_LENGTH);
            System.arraycopy(input, GCM_IV_LENGTH, actualCiphertext, 0, actualCiphertext.length);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec);
            byte[] decrypted = cipher.doFinal(actualCiphertext);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption failed", e);
        }
    }

    /**
     * 使用应用级上下文作为 AAD 写入 v2 密文。
     *
     * <p>应用级 AAD 仅认证密文所属应用，不提供字段或记录级绑定。
     */
    public static String encrypt(String plaintext, String key, String aad) {
        if (plaintext == null || plaintext.isEmpty()) return plaintext;
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.ENCRYPT_MODE, keySpec(key), new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            cipher.updateAAD(toApplicationAad(aad));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] output = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, output, 0, iv.length);
            System.arraycopy(ciphertext, 0, output, iv.length, ciphertext.length);
            return V2_PREFIX + Base64.getEncoder().encodeToString(output);
        } catch (Exception e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    /** 读取 v1 密文或带有应用级 AAD 的 v2 密文。 */
    public static String decrypt(String ciphertext, String key, String aad) {
        if (ciphertext == null || ciphertext.isEmpty()) return ciphertext;
        if (!ciphertext.startsWith(V2_PREFIX)) {
            return decrypt(ciphertext, key);
        }
        try {
            byte[] input = Base64.getDecoder().decode(ciphertext.substring(V2_PREFIX.length()));
            if (input.length < GCM_IV_LENGTH + 1) {
                throw new IllegalArgumentException("Invalid ciphertext");
            }
            byte[] iv = new byte[GCM_IV_LENGTH];
            byte[] actualCiphertext = new byte[input.length - GCM_IV_LENGTH];
            System.arraycopy(input, 0, iv, 0, iv.length);
            System.arraycopy(input, iv.length, actualCiphertext, 0, actualCiphertext.length);
            Cipher cipher = initCipher(Cipher.DECRYPT_MODE, key, aad, iv);
            byte[] decrypted = cipher.doFinal(actualCiphertext);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decryption failed", e);
        }
    }

    // Base64 解码异常可能带入密钥字符片段，转换为固定描述且不保留原始 cause。
    @SuppressWarnings("PMD.PreserveStackTrace")
    private static byte[] decodeKey(String key) {
        if (!StringUtils.hasText(key)) {
            throw new IllegalArgumentException(INVALID_KEY_MESSAGE);
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(key);
            if (decoded.length != 16 && decoded.length != 24 && decoded.length != 32) {
                throw new IllegalArgumentException(INVALID_KEY_MESSAGE);
            }
            return decoded;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(INVALID_KEY_MESSAGE);
        }
    }

    private static SecretKeySpec keySpec(String key) {
        return new SecretKeySpec(decodeKey(key), ALGORITHM);
    }

    private static Cipher initCipher(int mode, String key, String aad, byte[] iv)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, keySpec(key), new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        cipher.updateAAD(toApplicationAad(aad));
        return cipher;
    }

    private static byte[] toApplicationAad(String context) {
        if (!StringUtils.hasText(context)) {
            throw new IllegalArgumentException(
                    "crypto context must not be blank for v2 ciphertext");
        }
        return (V2_AAD_PREFIX + context).getBytes(StandardCharsets.UTF_8);
    }
}
