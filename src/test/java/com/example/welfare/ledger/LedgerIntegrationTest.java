package com.example.welfare.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import com.example.welfare.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class LedgerIntegrationTest {

    @Autowired
    LedgerService ledger;

    @Autowired
    JdbcClient jdbc;

    @Test
    void allocationDebitsEmployerFundingAndCreditsEmployeeWallet() {
        UUID employer = UUID.randomUUID();
        UUID employee = UUID.randomUUID();

        ledger.fundEmployer(employer, 100_00, "fund-" + employer);
        ledger.allocate(employer, employee, 30_00, "alloc-" + employee);

        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isEqualTo(70_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, employee)).isEqualTo(30_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYER_CONTRIBUTION, employer)).isEqualTo(-100_00);
    }

    @Test
    void everyTransactionIsRecordedAsBalancedPostings() {
        UUID employer = UUID.randomUUID();
        UUID employee = UUID.randomUUID();
        String reference = "alloc-" + employee;

        ledger.fundEmployer(employer, 50_00, "fund-" + employer);
        ledger.allocate(employer, employee, 20_00, reference);

        List<Long> amounts = jdbc.sql("""
                        select p.amount_minor from postings p
                        join journal_transactions t on t.id = p.transaction_id
                        where t.reference = :ref order by p.amount_minor""")
                .param("ref", reference)
                .query(Long.class).list();
        assertThat(amounts).containsExactly(-20_00L, 20_00L);
    }

    @Test
    void allocationThatWouldOverdrawFundingIsRejectedAndChangesNothing() {
        UUID employer = UUID.randomUUID();
        UUID employee = UUID.randomUUID();
        ledger.fundEmployer(employer, 10_00, "fund-" + employer);

        assertThatThrownBy(() -> ledger.allocate(employer, employee, 10_01, "alloc-" + employee))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(ledger.balanceOf(AccountType.EMPLOYER_FUNDING, employer)).isEqualTo(10_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_WALLET, employee)).isZero();
        assertThat(jdbc.sql("select count(*) from journal_transactions where reference = :ref")
                .param("ref", "alloc-" + employee).query(Long.class).single()).isZero();
    }

    @Test
    void unbalancedTransactionIsRefused() {
        UUID a = ledger.openAccount(AccountType.EMPLOYER_FUNDING, UUID.randomUUID());
        UUID b = ledger.openAccount(AccountType.EMPLOYEE_WALLET, UUID.randomUUID());

        assertThatThrownBy(() -> ledger.post("unbalanced-" + a, "TEST",
                List.of(new Posting(a, -5_00), new Posting(b, 4_00))))
                .isInstanceOf(UnbalancedTransactionException.class);
    }

    @Test
    void amountsMustBePositive() {
        UUID employer = UUID.randomUUID();
        assertThatThrownBy(() -> ledger.fundEmployer(employer, 0, "zero-" + employer))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.allocate(employer, UUID.randomUUID(), -1, "neg-" + employer))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sumOfAllAccountsStaysZeroAndOnlySourceAccountsGoNegative() {
        Random random = new Random(42);
        List<UUID> employers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UUID employer = UUID.randomUUID();
            employers.add(employer);
            ledger.fundEmployer(employer, 1_000_00, "fund-" + employer);
        }

        for (int i = 0; i < 200; i++) {
            UUID employer = employers.get(random.nextInt(employers.size()));
            long amount = 1 + random.nextInt(50_00);
            try {
                ledger.allocate(employer, UUID.randomUUID(), amount, "random-" + employer + "-" + i);
            } catch (InsufficientFundsException expected) {
                // rejected allocations are part of the scenario
            }
            assertThat(ledger.sumOfAllBalances()).isZero();
        }

        assertThat(jdbc.sql("""
                        select count(*) from accounts
                        where balance_minor < 0 and type <> 'EMPLOYER_CONTRIBUTION'""")
                .query(Long.class).single()).isZero();
    }
}
