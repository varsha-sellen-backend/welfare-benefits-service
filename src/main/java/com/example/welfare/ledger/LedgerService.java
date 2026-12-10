package com.example.welfare.ledger;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Double-entry ledger in integer minor units.
 *
 * <p>Every transaction is a set of postings that sum to zero, so the sum of all account balances is
 * always zero. Balances are updated with optimistic locking (a version column): a concurrent change
 * makes the update fail and the caller's transaction rolls back instead of overwriting a balance.
 * A transaction's reference is unique, which makes posting the same reference twice a no-op.
 */
@Service
public class LedgerService {

    private final LedgerRepository repository;

    public LedgerService(LedgerRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID openAccount(AccountType type, UUID ownerId) {
        return repository.openAccount(type, ownerId);
    }

    /** Money enters the platform: debit the employer contribution account, credit the funding account. */
    @Transactional
    public LedgerTransaction fundEmployer(UUID employerId, long amountMinor, String reference) {
        requirePositive(amountMinor);
        UUID contribution = repository.openAccount(AccountType.EMPLOYER_CONTRIBUTION, employerId);
        UUID funding = repository.openAccount(AccountType.EMPLOYER_FUNDING, employerId);
        return post(reference, "FUNDING", List.of(
                new Posting(contribution, -amountMinor),
                new Posting(funding, amountMinor)));
    }

    /** Debit the employer funding account and credit the employee wallet. */
    @Transactional
    public LedgerTransaction allocate(UUID employerId, UUID employeeId, long amountMinor, String reference) {
        requirePositive(amountMinor);
        UUID funding = repository.openAccount(AccountType.EMPLOYER_FUNDING, employerId);
        UUID wallet = repository.openAccount(AccountType.EMPLOYEE_WALLET, employeeId);
        return post(reference, "ALLOCATION", List.of(
                new Posting(funding, -amountMinor),
                new Posting(wallet, amountMinor)));
    }

    /**
     * Posts a balanced transaction. If the reference was already posted, nothing changes and the
     * existing transaction is returned with {@code applied = false}.
     */
    @Transactional
    public LedgerTransaction post(String reference, String kind, List<Posting> postings) {
        long sum = postings.stream().mapToLong(Posting::amountMinor).sum();
        if (sum != 0) {
            throw new UnbalancedTransactionException(sum);
        }
        Optional<UUID> existing = repository.findTransaction(reference);
        if (existing.isPresent()) {
            return new LedgerTransaction(existing.get(), reference, false);
        }

        // Apply in a stable order so concurrent transactions touch accounts in the same sequence.
        List<Posting> ordered = postings.stream().sorted(Comparator.comparing(Posting::accountId)).toList();
        for (Posting posting : ordered) {
            var account = repository.load(posting.accountId());
            long newBalance = Math.addExact(account.balanceMinor(), posting.amountMinor());
            if (newBalance < 0 && !account.type().mayGoNegative()) {
                throw new InsufficientFundsException(account.id(), account.balanceMinor(), posting.amountMinor());
            }
            if (!repository.updateBalance(account.id(), account.version(), newBalance)) {
                throw new OptimisticLockingFailureException("Account " + account.id() + " changed concurrently");
            }
        }

        UUID transactionId = repository.insertTransaction(reference, kind)
                .orElseThrow(() -> new DuplicateKeyException("Reference " + reference + " posted concurrently"));
        for (Posting posting : ordered) {
            repository.insertPosting(transactionId, posting);
        }
        return new LedgerTransaction(transactionId, reference, true);
    }

    @Transactional(readOnly = true)
    public long balanceOf(AccountType type, UUID ownerId) {
        return repository.balanceOf(type, ownerId);
    }

    @Transactional(readOnly = true)
    public long sumOfAllBalances() {
        return repository.sumOfAllBalances();
    }

    private static void requirePositive(long amountMinor) {
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Amount must be positive, was " + amountMinor);
        }
    }
}
