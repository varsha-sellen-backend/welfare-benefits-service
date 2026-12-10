package com.example.welfare.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.spending.SpendService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/**
 * Corrupts the database on purpose, so it runs in its own Spring context (and its own containers):
 * the property below exists only to give this class a separate context.
 */
@IntegrationTest
@TestPropertySource(properties = "welfare.test.context=reconciliation")
class ReconciliationTest {

    @Autowired
    ReconciliationJob reconciliation;

    @Autowired
    TestData testData;

    @Autowired
    SpendService spends;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TestRestTemplate http;

    @Test
    void aConsistentLedgerReconcilesCleanlyAndThenEveryKindOfCorruptionIsReported() {
        UUID employee = testData.employeeWithWallet(100_00);
        spends.capture(spends.authorize(employee, UUID.randomUUID(), 30_00, "k-" + UUID.randomUUID()).id(), 30_00);

        ReconciliationReport clean = reconciliation.run();
        assertThat(clean.status()).isEqualTo(ReconciliationStatus.OK);
        assertThat(clean.discrepancies()).isEmpty();
        assertThat(clean.accountsChecked()).isPositive();

        // A balance edited behind the ledger's back: account no longer matches its postings, sum is not zero
        jdbc.sql("update accounts set balance_minor = balance_minor + 1 where type = :type and owner_id = :owner")
                .param("type", AccountType.EMPLOYEE_WALLET.name()).param("owner", employee).update();
        // An unbalanced journal transaction
        UUID tx = UUID.randomUUID();
        UUID wallet = jdbc.sql("select id from accounts where type = 'EMPLOYEE_WALLET' and owner_id = :o")
                .param("o", employee).query(UUID.class).single();
        jdbc.sql("insert into journal_transactions (id, reference, kind) values (:id, :ref, 'TEST')")
                .param("id", tx).param("ref", "corrupt-" + tx).update();
        jdbc.sql("insert into postings (transaction_id, account_id, amount_minor) values (:tx, :a, 5)")
                .param("tx", tx).param("a", wallet).update();
        // An applied allocation line with no ledger transaction behind it
        jdbc.sql("""
                insert into allocation_batches (batch_id, employer_id, content_hash, status, total_lines, rule_version)
                select 'ghost', employer_id, repeat('0', 64), 'COMPLETED', 1, 1 from employees where id = :e""")
                .param("e", employee).update();
        jdbc.sql("""
                insert into allocation_lines (batch_id, line_no, employee_id, category, amount_minor, status)
                values ('ghost', 1, :e, 'MEAL', 1, 'APPLIED')""").param("e", employee).update();

        ReconciliationReport broken = reconciliation.run();

        assertThat(broken.status()).isEqualTo(ReconciliationStatus.DISCREPANCIES);
        List<DiscrepancyType> types = broken.discrepancies().stream().map(Discrepancy::type).toList();
        assertThat(types).contains(
                DiscrepancyType.LEDGER_NOT_ZERO_SUM,
                DiscrepancyType.ACCOUNT_BALANCE_MISMATCH,
                DiscrepancyType.UNBALANCED_TRANSACTION,
                DiscrepancyType.APPLIED_LINE_WITHOUT_LEDGER_ENTRY);
        assertThat(broken.discrepancies())
                .filteredOn(d -> d.type() == DiscrepancyType.UNBALANCED_TRANSACTION)
                .singleElement().satisfies(d -> assertThat(d.subject()).isEqualTo(tx.toString()));

        ReconciliationReport latest = http.getForObject("/reconciliation/runs/latest", ReconciliationReport.class);
        assertThat(latest.runId()).isEqualTo(broken.runId());
        assertThat(latest.status()).isEqualTo(ReconciliationStatus.DISCREPANCIES);
    }
}
