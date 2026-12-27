package user.mfa;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.auction.exception.ServiceException;
import com.auction.exception.ServiceException.ServiceErrorType;

/** Keeps the secrets of authenticator apps unreadable for somebody who only has the database (AES-256-GCM). */
@Component
class SecretCipher {
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    /** Null if two-step login is not configured, which only the prod profile refuses. */
    private final SecretKeySpec key;

    SecretCipher(@Value("${mfa.encryption-key:}") String hexKey) {
        if (hexKey.isBlank()) {
            key = null;
            return;
        }
        if (!hexKey.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException("MFA_ENCRYPTION_KEY must be 64 hex digits: openssl rand -hex 32");
        }
        key = new SecretKeySpec(HexFormat.of().parseHex(hexKey), "AES");
    }

    /** The user is part of the seal, so a secret copied to another account does not open. */
    String encrypt(int userId, byte[] secret) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, userId, iv, secret);
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
    }

    byte[] decrypt(int userId, String stored) {
        ByteBuffer bytes = ByteBuffer.wrap(Base64.getDecoder().decode(stored));
        byte[] iv = new byte[IV_BYTES];
        bytes.get(iv);
        byte[] sealed = new byte[bytes.remaining()];
        bytes.get(sealed);
        return run(Cipher.DECRYPT_MODE, userId, iv, sealed);
    }

    private byte[] run(int mode, int userId, byte[] iv, byte[] input) {
        if (key == null) {
            throw new ServiceException(ServiceErrorType.PRECONDITION_FAILED, "Two-step login is not configured on this server");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(ByteBuffer.allocate(Integer.BYTES).putInt(userId).array());
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot read the two-step login secret of user " + userId
                + ". Was MFA_ENCRYPTION_KEY changed?", e);
        }
    }
}
