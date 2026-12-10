package com.example.welfare.rollout;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * Deterministic percentage bucketing. An employer's bucket (0..99) depends only on the rollout's salt and
 * the employer id, so it is the same on every node and every run. An employer is included when its bucket
 * is below the percentage, which means raising the percentage only ever adds employers.
 */
public final class Bucketing {

    private Bucketing() {
    }

    public static int bucket(String salt, UUID employerId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((salt + ":" + employerId).getBytes(StandardCharsets.UTF_8));
            long unsigned = Integer.toUnsignedLong(ByteBuffer.wrap(hash, 0, 4).getInt());
            return (int) (unsigned % 100);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean included(String salt, UUID employerId, int percentage) {
        return bucket(salt, employerId) < percentage;
    }
}
