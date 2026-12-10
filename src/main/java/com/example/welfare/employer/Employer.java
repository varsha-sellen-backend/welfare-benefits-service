package com.example.welfare.employer;

import java.time.Instant;
import java.util.UUID;

public record Employer(UUID id, String legalName, String vatNumber, EmployerStatus status, Instant createdAt) {
}
