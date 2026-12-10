package com.example.welfare.employee;

import java.util.UUID;

/** Outcome of one input row. {@code row} is 1-based, in request order. */
public record EnrolmentRowResult(int row, String externalRef, RowStatus status, UUID employeeId,
                                 EnrolmentRejection reason) {

    static EnrolmentRowResult accepted(int row, String externalRef, UUID employeeId) {
        return new EnrolmentRowResult(row, externalRef, RowStatus.ACCEPTED, employeeId, null);
    }

    static EnrolmentRowResult rejected(int row, String externalRef, EnrolmentRejection reason) {
        return new EnrolmentRowResult(row, externalRef, RowStatus.REJECTED, null, reason);
    }
}
