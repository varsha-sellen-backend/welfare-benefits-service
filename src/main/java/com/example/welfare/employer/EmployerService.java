package com.example.welfare.employer;

import java.util.UUID;

import com.example.welfare.common.NotFoundException;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmployerService {

    private final EmployerRepository repository;
    private final LedgerService ledger;

    public EmployerService(EmployerRepository repository, LedgerService ledger) {
        this.repository = repository;
        this.ledger = ledger;
    }

    /** Registers an employer in PENDING status. The same VAT number never creates a second employer. */
    @Transactional
    public Employer register(String legalName, String rawVatNumber) {
        if (legalName == null || legalName.isBlank()) {
            throw new IllegalArgumentException("legalName is required");
        }
        VatNumber vat = VatNumber.parse(rawVatNumber);
        UUID id = repository.insert(legalName.strip(), vat.value())
                .orElseThrow(() -> new DuplicateVatNumberException(
                        "An employer with VAT number " + vat.value() + " is already registered"));
        return get(id);
    }

    @Transactional(readOnly = true)
    public Employer get(UUID id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("Employer " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public Employer requireActive(UUID id) {
        Employer employer = get(id);
        if (employer.status() != EmployerStatus.ACTIVE) {
            throw new EmployerNotActiveException("Employer " + id + " is " + employer.status() + ", not ACTIVE");
        }
        return employer;
    }

    /** Pays money into the employer's funding account. Returns the new funding balance. */
    @Transactional
    public long fund(UUID employerId, long amountMinor, String reference) {
        requireActive(employerId);
        ledger.fundEmployer(employerId, amountMinor, reference);
        return ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employerId);
    }
}
