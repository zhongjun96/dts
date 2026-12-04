package com.zhongjun.dts.service;

import com.zhongjun.dts.config.DtsProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

@Service
public class CryptoService {

    private static final String PREFIX = "v1:";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private final DtsProperties properties;
    private final SecureRandom random = new SecureRandom();
    private SecretKeySpec key;

    public CryptoService(DtsProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() throws Exception {
        byte[] keyBytes = null;
        String env = System.getenv("DTS_SECRET_KEY");
        if (env != null && !env.isBlank()) {
            keyBytes = Base64.getDecoder().decode(env.trim());
        }
        if (keyBytes == null) {
            Path file = Path.of(properties.getSecretFile());
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) {
                keyBytes = Base64.getDecoder().decode(Files.readString(file).trim());
            } else {
                keyBytes = new byte[32];
                random.nextBytes(keyBytes);
                Files.writeString(file, Base64.getEncoder().encodeToString(keyBytes));
                trySetOwnerOnly(file);
            }
        }
        if (keyBytes.length != 16 && keyBytes.length != 24 && keyBytes.length != 32) {
            throw new IllegalStateException("DTS_SECRET_KEY must be 16/24/32 bytes after base64 decode");
        }
        this.key = new SecretKeySpec(keyBytes, "AES");
    }

    private void trySetOwnerOnly(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {
            // non-POSIX filesystem
        }
    }

    public String encrypt(String plain) {
        if (plain == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("encrypt failed", e);
        }
    }

    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isBlank()) return "";
        if (!cipherText.startsWith(PREFIX)) {
            return cipherText;
        }
        try {
            byte[] all = Base64.getDecoder().decode(cipherText.substring(PREFIX.length()));
            byte[] iv = new byte[IV_LEN];
            byte[] data = new byte[all.length - IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            System.arraycopy(all, IV_LEN, data, 0, data.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("decrypt failed", e);
        }
    }
}
