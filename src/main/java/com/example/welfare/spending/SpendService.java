package com.example.welfare.spending;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.welfare.common.NotFoundException;
import com.example.welfare.common.OptimisticRetry;
import com.example.welfare.employee.EnrolmentService;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import com.example.welfare.ledger.PostResult;
import com.example.welfare.ledger.Posting;
import com.example.welfare.outbox.OutboxWriter;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Employee spending as authorization, capture (or void) and refund, all as ledger transactions:
 * <ul>
 *   <li>authorize: wallet to hold</li>
 *   <li>capture: hold to merchant, any uncaptured rest back to the wallet</li>
 *   <li>void: hold back to the wallet</li>
 *   <li>refund: merchant back to the wallet, up to the captured amount</li>
 * </ul>
 * Wallet balances and spends are both updated with optimistic locking; on a conflict the whole operation
 * is retried against fresh balances, so two concurrent spends can never overdraw a wallet.
 */
@Service
public class SpendService {

    private final SpendRepository repository;
    private final LedgerService ledger;
    private final EnrolmentService enrolment;
    private final OptimisticRetry retry;
    private final OutboxWriter outbox;

    public SpendService(SpendRepository repository, LedgerService ledger, EnrolmentService enrolment,
                        OptimisticRetry retry, OutboxWriter outbox) {
        this.repository = repository;
        this.ledger = ledger;
        this.enrolment = enrolment;
        this.retry = retry;
        this.outbox = outbox;
    }

    public Spend authorize(UUID employeeId, UUID merchantId, long amountMinor, String idempotencyKey) {
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("amountMinor must be positive");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }
        if (!enrolment.exists(employeeId)) {
            throw new NotFoundException("Employee " + employeeId + " not found");
        }
        return retry.inTransaction(() -> {
            var existing = repository.findByKey(idempotencyKey);
            if (existing.isPresent()) {
                return existing.get().spend();
            }
            UUID id = UUID.randomUUID();
            if (!repository.insert(id, employeeId, merchantId, amountMinor, idempotencyKey)) {
                return repository.findByKey(idempotencyKey).orElseThrow().spend();
            }
            PostResult result = ledger.tryTransfer(reference(id, "auth"), "SPEND_AUTHORIZATION",
                    AccountType.EMPLOYEE_WALLET, employeeId, AccountType.EMPLOYEE_HOLD, employeeId, amountMinor);
            if (!result.isApplied()) {
                repository.update(id, 0, SpendStatus.DECLINED, 0, 0, "INSUFFICIENT_FUNDS");
            }
            return get(id);
        });
    }

    public Spend capture(UUID spendId, long amountMinor) {
        return retry.inTransaction(() -> {
            var row = load(spendId);
            Spend spend = row.spend();
            require(spend.status() == SpendStatus.AUTHORIZED, "Only an AUTHORIZED spend can be captured, this one is "
                    + spend.status());
            require(amountMinor > 0 && amountMinor <= spend.authorizedMinor(),
                    "Capture must be between 1 and the authorized " + spend.authorizedMinor());
            casUpdate(row, SpendStatus.CAPTURED, amountMinor, 0);

            long released = spend.authorizedMinor() - amountMinor;
            UUID hold = ledger.accountId(AccountType.EMPLOYEE_HOLD, spend.employeeId());
            UUID merchant = ledger.accountId(AccountType.MERCHANT_SETTLEMENT, spend.merchantId());
            UUID wallet = ledger.accountId(AccountType.EMPLOYEE_WALLET, spend.employeeId());
            List<Posting> postings = released == 0
                    ? List.of(new Posting(hold, -amountMinor), new Posting(merchant, amountMinor))
                    : List.of(new Posting(hold, -spend.authorizedMinor()), new Posting(merchant, amountMinor),
                            new Posting(wallet, released));
            requireApplied(ledger.tryPost(reference(spendId, "capture"), "SPEND_CAPTURE", postings));
            outbox.append(OutboxWriter.BENEFIT_SPENT, spend.employeeId().toString(), Map.of(
                    "spendId", spendId,
                    "employeeId", spend.employeeId(),
                    "merchantId", spend.merchantId(),
                    "amountMinor", amountMinor,
                    "currency", "EUR"));
            return get(spendId);
        });
    }

    public Spend voidAuthorization(UUID spendId) {
        return retry.inTransaction(() -> {
            var row = load(spendId);
            Spend spend = row.spend();
            require(spend.status() == SpendStatus.AUTHORIZED, "Only an AUTHORIZED spend can be voided, this one is "
                    + spend.status());
            casUpdate(row, SpendStatus.VOIDED, 0, 0);
            requireApplied(ledger.tryTransfer(reference(spendId, "void"), "SPEND_VOID",
                    AccountType.EMPLOYEE_HOLD, spend.employeeId(), AccountType.EMPLOYEE_WALLET, spend.employeeId(),
                    spend.authorizedMinor()));
            return get(spendId);
        });
    }

    public Spend refund(UUID spendId, long amountMinor) {
        return retry.inTransaction(() -> {
            var row = load(spendId);
            Spend spend = row.spend();
            require(spend.status() == SpendStatus.CAPTURED || spend.status() == SpendStatus.PARTIALLY_REFUNDED,
                    "Only a captured spend can be refunded, this one is " + spend.status());
            long refunded = spend.refundedMinor() + amountMinor;
            require(amountMinor > 0 && refunded <= spend.capturedMinor(),
                    "Refunds cannot exceed the captured " + spend.capturedMinor() + " (already refunded "
                            + spend.refundedMinor() + ")");
            SpendStatus status = refunded == spend.capturedMinor() ? SpendStatus.REFUNDED : SpendStatus.PARTIALLY_REFUNDED;
            casUpdate(row, status, spend.capturedMinor(), refunded);
            requireApplied(ledger.tryTransfer(reference(spendId, "refund:" + (row.version() + 1)), "SPEND_REFUND",
                    AccountType.MERCHANT_SETTLEMENT, spend.merchantId(), AccountType.EMPLOYEE_WALLET,
                    spend.employeeId(), amountMinor));
            return get(spendId);
        });
    }

    public Spend get(UUID spendId) {
        return load(spendId).spend();
    }

    private SpendRepository.SpendRow load(UUID spendId) {
        return repository.find(spendId).orElseThrow(() -> new NotFoundException("Spend " + spendId + " not found"));
    }

    private void casUpdate(SpendRepository.SpendRow row, SpendStatus status, long captured, long refunded) {
        if (!repository.update(row.spend().id(), row.version(), status, captured, refunded, null)) {
            throw new OptimisticLockingFailureException("Spend " + row.spend().id() + " changed concurrently");
        }
    }

    private static void requireApplied(PostResult result) {
        if (result.status() != PostResult.Status.APPLIED) {
            throw new InvalidSpendStateException("Ledger refused the movement: " + result.status());
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidSpendStateException(message);
        }
    }

    private static String reference(UUID spendId, String step) {
        return "spend:" + spendId + ":" + step;
    }
}
