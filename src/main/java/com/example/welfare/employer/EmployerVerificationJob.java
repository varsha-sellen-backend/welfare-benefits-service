package com.example.welfare.employer;

import java.util.UUID;

import com.example.welfare.common.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The mock verification step: PENDING employers become ACTIVE or REJECTED. */
@Component
public class EmployerVerificationJob {

    private static final Logger log = LoggerFactory.getLogger(EmployerVerificationJob.class);

    private final EmployerRepository repository;
    private final VatVerificationClient client;

    public EmployerVerificationJob(EmployerRepository repository, VatVerificationClient client) {
        this.repository = repository;
        this.client = client;
    }

    @Scheduled(fixedDelayString = "${welfare.verification.interval:PT10S}")
    public void verifyPending() {
        for (UUID id : repository.pendingIds(100)) {
            verify(id);
        }
    }

    @Transactional
    public EmployerStatus verify(UUID id) {
        Employer employer = repository.find(id).orElseThrow(() -> new NotFoundException("Employer " + id + " not found"));
        if (employer.status() != EmployerStatus.PENDING) {
            return employer.status();
        }
        EmployerStatus result = client.isRegistered(new VatNumber(employer.vatNumber()))
                ? EmployerStatus.ACTIVE
                : EmployerStatus.REJECTED;
        repository.completeVerification(id, result);
        log.info("Employer {} verification finished: {}", id, result);
        return result;
    }
}
