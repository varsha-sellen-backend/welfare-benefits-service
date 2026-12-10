package com.example.welfare.employee;

import java.util.List;
import java.util.UUID;

public record EnrolmentReport(UUID employerId, int accepted, int rejected, List<EnrolmentRowResult> rows) {
}
