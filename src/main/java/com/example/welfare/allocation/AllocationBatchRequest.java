package com.example.welfare.allocation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

public record AllocationBatchRequest(String batchId, UUID employerId, List<AllocationLine> lines) {

    public AllocationBatchRequest {
        if (batchId == null || batchId.isBlank()) {
            throw new IllegalArgumentException("batchId is required");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("A batch needs at least one line");
        }
        for (AllocationLine line : lines) {
            if (line.amountMinor() <= 0) {
                throw new IllegalArgumentException("Line amounts must be positive");
            }
        }
        lines = List.copyOf(lines);
    }

    /** Fingerprint of the content, used to tell a genuine retry from a different batch reusing an id. */
    String contentHash() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(employerId.toString().getBytes(StandardCharsets.UTF_8));
            for (AllocationLine line : lines) {
                digest.update(("|" + line.employeeId() + "," + line.category() + "," + line.amountMinor())
                        .getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
