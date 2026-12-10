package com.example.welfare.reconciliation;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Nightly check of the ledger invariants. All checks read one REPEATABLE READ snapshot, so they see the
 * ledger as of a single moment even while allocations and spends keep running. Each run is stored.
 */
@Component
public class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final ReconciliationChecks checks;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate snapshot;
    private final TransactionTemplate write;

    public ReconciliationJob(ReconciliationChecks checks, JdbcClient jdbc, ObjectMapper json, Clock clock,
                             PlatformTransactionManager transactionManager) {
        this.checks = checks;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.snapshot = new TransactionTemplate(transactionManager);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setReadOnly(true);
        this.write = new TransactionTemplate(transactionManager);
    }

    record Snapshot(List<Discrepancy> discrepancies, long accounts, long transactions) {
    }

    @Scheduled(cron = "${welfare.reconciliation.cron:0 30 2 * * *}", zone = "Europe/Rome")
    public ReconciliationReport run() {
        Instant started = clock.instant();
        Snapshot result = snapshot.execute(status ->
                new Snapshot(checks.all(), checks.countAccounts(), checks.countTransactions()));
        Instant finished = clock.instant();
        ReconciliationStatus status = result.discrepancies().isEmpty()
                ? ReconciliationStatus.OK
                : ReconciliationStatus.DISCREPANCIES;
        long runId = write.execute(tx -> jdbc.sql("""
                        insert into reconciliation_runs (started_at, finished_at, status, accounts_checked,
                            transactions_checked, discrepancies)
                        values (:started, :finished, :status, :accounts, :transactions, cast(:discrepancies as jsonb))
                        returning id""")
                .param("started", java.sql.Timestamp.from(started))
                .param("finished", java.sql.Timestamp.from(finished))
                .param("status", status.name())
                .param("accounts", result.accounts())
                .param("transactions", result.transactions())
                .param("discrepancies", toJson(result.discrepancies()))
                .query(Long.class).single());
        if (status == ReconciliationStatus.OK) {
            log.info("Reconciliation run {} OK: {} accounts, {} transactions", runId, result.accounts(),
                    result.transactions());
        } else {
            log.error("Reconciliation run {} found {} discrepancies", runId, result.discrepancies().size());
        }
        return new ReconciliationReport(runId, started, finished, status, result.accounts(), result.transactions(),
                result.discrepancies());
    }

    public Optional<ReconciliationReport> latest() {
        return jdbc.sql("select * from reconciliation_runs order by id desc limit 1")
                .query((rs, n) -> new ReconciliationReport(rs.getLong("id"),
                        rs.getTimestamp("started_at").toInstant(), rs.getTimestamp("finished_at").toInstant(),
                        ReconciliationStatus.valueOf(rs.getString("status")), rs.getLong("accounts_checked"),
                        rs.getLong("transactions_checked"), fromJson(rs.getString("discrepancies"))))
                .optional();
    }

    private String toJson(List<Discrepancy> discrepancies) {
        try {
            return json.writeValueAsString(discrepancies);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Discrepancy> fromJson(String text) {
        try {
            return json.readValue(text, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
