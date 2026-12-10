package com.example.welfare.ledger;

import java.util.ArrayList;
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

    /** Debit the employer funding account and credit the employee wallet. Throws if funding is short. */
    @Transactional
    public LedgerTransaction allocate(UUID employerId, UUID employeeId, long amountMinor, String reference) {
        PostResult result = tryAllocate(employerId, employeeId, amountMinor, reference);
        return toTransaction(result, reference);
    }

    /**
     * Same as {@link #allocate} but reports insufficient funds as a result instead of an exception, so a
     * caller can reject one line and keep its surrounding database transaction usable.
     */
    @Transactional
    public PostResult tryAllocate(UUID employerId, UUID employeeId, long amountMinor, String reference) {
        requirePositive(amountMinor);
        UUID funding = repository.openAccount(AccountType.EMPLOYER_FUNDING, employerId);
        UUID wallet = repository.openAccount(AccountType.EMPLOYEE_WALLET, employeeId);
        return tryPost(reference, "ALLOCATION", List.of(
                new Posting(funding, -amountMinor),
                new Posting(wallet, amountMinor)));
    }

    /** Moves an amount between two owners' accounts, opening the accounts if needed. */
    @Transactional
    public PostResult tryTransfer(String reference, String kind, AccountType fromType, UUID fromOwner,
                                  AccountType toType, UUID toOwner, long amountMinor) {
        requirePositive(amountMinor);
        UUID from = repository.openAccount(fromType, fromOwner);
        UUID to = repository.openAccount(toType, toOwner);
        return tryPost(reference, kind, List.of(new Posting(from, -amountMinor), new Posting(to, amountMinor)));
    }

    @Transactional
    public UUID accountId(AccountType type, UUID ownerId) {
        return repository.openAccount(type, ownerId);
    }

    /**
     * Posts a balanced transaction. If the reference was already posted, nothing changes and the
     * existing transaction is returned with {@code applied = false}.
     */
    @Transactional
    public LedgerTransaction post(String reference, String kind, List<Posting> postings) {
        return toTransaction(tryPost(reference, kind, postings), reference);
    }

    /**
     * Posts a balanced transaction, or reports why it could not. All accounts are checked before any
     * balance changes, so a rejected transaction leaves no partial updates behind.
     */
    @Transactional
    public PostResult tryPost(String reference, String kind, List<Posting> postings) {
        long sum = postings.stream().mapToLong(Posting::amountMinor).sum();
        if (sum != 0) {
            throw new UnbalancedTransactionException(sum);
        }
        Optional<UUID> existing = repository.findTransaction(reference);
        if (existing.isPresent()) {
            return PostResult.alreadyApplied(existing.get());
        }

        // Stable order so concurrent transactions touch accounts in the same sequence.
        List<Posting> ordered = postings.stream().sorted(Comparator.comparing(Posting::accountId)).toList();
        List<LedgerRepository.AccountRow> accounts = new ArrayList<>();
        for (Posting posting : ordered) {
            var account = repository.load(posting.accountId());
            long newBalance = Math.addExact(account.balanceMinor(), posting.amountMinor());
            if (newBalance < 0 && !account.type().mayGoNegative()) {
                return PostResult.insufficientFunds(account.id());
            }
            accounts.add(account);
        }
        for (int i = 0; i < ordered.size(); i++) {
            var account = accounts.get(i);
            long newBalance = account.balanceMinor() + ordered.get(i).amountMinor();
            if (!repository.updateBalance(account.id(), account.version(), newBalance)) {
                throw new OptimisticLockingFailureException("Account " + account.id() + " changed concurrently");
            }
        }

        UUID transactionId = repository.insertTransaction(reference, kind)
                .orElseThrow(() -> new DuplicateKeyException("Reference " + reference + " posted concurrently"));
        for (Posting posting : ordered) {
            repository.insertPosting(transactionId, posting);
        }
        return PostResult.applied(transactionId);
    }

    private LedgerTransaction toTransaction(PostResult result, String reference) {
        return switch (result.status()) {
            case APPLIED -> new LedgerTransaction(result.transactionId(), reference, true);
            case ALREADY_APPLIED -> new LedgerTransaction(result.transactionId(), reference, false);
            case INSUFFICIENT_FUNDS -> {
                long balance = repository.load(result.rejectedAccountId()).balanceMinor();
                throw new InsufficientFundsException(result.rejectedAccountId(), balance);
            }
        };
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
