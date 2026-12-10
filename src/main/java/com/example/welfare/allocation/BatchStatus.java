package com.example.welfare.allocation;

public enum BatchStatus {
    /** Registered; lines are being applied. A batch left in this state after a crash resumes on resubmission. */
    PROCESSING,
    COMPLETED
}
