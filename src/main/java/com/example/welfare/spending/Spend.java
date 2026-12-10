package com.example.welfare.spending;

import java.util.UUID;

public record Spend(UUID id, UUID employeeId, UUID merchantId, SpendStatus status, long authorizedMinor,
                    long capturedMinor, long refundedMinor, String declineReason) {
}
