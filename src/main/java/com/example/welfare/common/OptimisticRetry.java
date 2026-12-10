package com.example.welfare.common;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

import com.example.welfare.observability.WelfareMetrics;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs work in a fresh transaction and retries it when an optimistic lock (version check) fails.
 * Each attempt re-reads the current balances, so a retry can still be declined: it never overwrites.
 */
@Component
public class OptimisticRetry {

    static final int MAX_ATTEMPTS = 25;

    private final TransactionTemplate transactions;
    private final WelfareMetrics metrics;

    public OptimisticRetry(TransactionTemplate transactions, WelfareMetrics metrics) {
        this.transactions = transactions;
        this.metrics = metrics;
    }

    public <T> T inTransaction(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transactions.execute(status -> work.get());
            } catch (OptimisticLockingFailureException | DuplicateKeyException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw new ConcurrentUpdateException("Gave up after " + attempt + " concurrent update conflicts", e);
                }
                metrics.optimisticRetry();
                backOff(attempt);
            }
        }
    }

    private static void backOff(int attempt) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(1, 2L + 3L * attempt));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
