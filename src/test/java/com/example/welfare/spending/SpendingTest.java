package com.example.welfare.spending;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.example.welfare.IntegrationTest;
import com.example.welfare.TestData;
import com.example.welfare.ledger.AccountType;
import com.example.welfare.ledger.LedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

@IntegrationTest
class SpendingTest {

    @Autowired
    SpendService spends;

    @Autowired
    LedgerService ledger;

    @Autowired
    TestData testData;

    @Autowired
    TestRestTemplate http;

    final UUID merchant = UUID.randomUUID();

    @Test
    void authorizeHoldsTheAmountAndCaptureMovesItToTheMerchantReleasingTheRest() {
        UUID employee = testData.employeeWithWallet(100_00);

        Spend authorized = spends.authorize(employee, merchant, 30_00, key());
        assertThat(authorized.status()).isEqualTo(SpendStatus.AUTHORIZED);
        assertThat(wallet(employee)).isEqualTo(70_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_HOLD, employee)).isEqualTo(30_00);

        Spend captured = spends.capture(authorized.id(), 25_00);

        assertThat(captured.status()).isEqualTo(SpendStatus.CAPTURED);
        assertThat(captured.capturedMinor()).isEqualTo(25_00);
        assertThat(wallet(employee)).isEqualTo(75_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_HOLD, employee)).isZero();
        assertThat(ledger.balanceOf(AccountType.MERCHANT_SETTLEMENT, merchant)).isEqualTo(25_00);
        assertThat(ledger.sumOfAllBalances()).isZero();
    }

    @Test
    void authorizationOverTheWalletBalanceIsDeclinedAndMovesNothing() {
        UUID employee = testData.employeeWithWallet(20_00);

        Spend declined = spends.authorize(employee, merchant, 20_01, key());

        assertThat(declined.status()).isEqualTo(SpendStatus.DECLINED);
        assertThat(declined.declineReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(wallet(employee)).isEqualTo(20_00);
    }

    @Test
    void retryingAnAuthorizationWithTheSameKeyReturnsTheSameSpend() {
        UUID employee = testData.employeeWithWallet(100_00);
        String key = key();

        Spend first = spends.authorize(employee, merchant, 40_00, key);
        Spend retry = spends.authorize(employee, merchant, 40_00, key);

        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(wallet(employee)).isEqualTo(60_00);
    }

    @Test
    void voidReleasesTheHoldBackToTheWallet() {
        UUID employee = testData.employeeWithWallet(100_00);
        Spend authorized = spends.authorize(employee, merchant, 30_00, key());

        Spend voided = spends.voidAuthorization(authorized.id());

        assertThat(voided.status()).isEqualTo(SpendStatus.VOIDED);
        assertThat(wallet(employee)).isEqualTo(100_00);
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_HOLD, employee)).isZero();
    }

    @Test
    void refundsReturnMoneyFromTheMerchantUpToTheCapturedAmount() {
        UUID employee = testData.employeeWithWallet(100_00);
        Spend captured = spends.capture(spends.authorize(employee, merchant, 50_00, key()).id(), 50_00);

        Spend partial = spends.refund(captured.id(), 20_00);
        assertThat(partial.status()).isEqualTo(SpendStatus.PARTIALLY_REFUNDED);
        assertThat(wallet(employee)).isEqualTo(70_00);

        Spend full = spends.refund(captured.id(), 30_00);
        assertThat(full.status()).isEqualTo(SpendStatus.REFUNDED);
        assertThat(wallet(employee)).isEqualTo(100_00);
        assertThat(ledger.balanceOf(AccountType.MERCHANT_SETTLEMENT, merchant)).isZero();

        assertThatThrownBy(() -> spends.refund(captured.id(), 1)).isInstanceOf(InvalidSpendStateException.class);
    }

    @Test
    void captureCannotExceedTheAuthorizationOrHappenTwice() {
        UUID employee = testData.employeeWithWallet(100_00);
        Spend authorized = spends.authorize(employee, merchant, 30_00, key());

        assertThatThrownBy(() -> spends.capture(authorized.id(), 30_01)).isInstanceOf(InvalidSpendStateException.class);
        spends.capture(authorized.id(), 30_00);
        assertThatThrownBy(() -> spends.capture(authorized.id(), 1)).isInstanceOf(InvalidSpendStateException.class);
    }

    @Test
    void twoConcurrentSpendsNeverOverdrawAWallet() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 30; round++) {
                UUID employee = testData.employeeWithWallet(100_00);
                CyclicBarrier start = new CyclicBarrier(2);
                List<Future<Spend>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return spends.authorize(employee, merchant, 60_00, key());
                    }));
                }
                long authorized = 0;
                for (Future<Spend> result : results) {
                    if (result.get().status() == SpendStatus.AUTHORIZED) {
                        authorized++;
                    }
                }
                assertThat(authorized).as("round %d", round).isEqualTo(1);
                assertThat(wallet(employee)).isEqualTo(40_00);
                assertThat(ledger.balanceOf(AccountType.EMPLOYEE_HOLD, employee)).isEqualTo(60_00);
            }
        }
    }

    @Test
    void manyConcurrentSpendsAuthorizeExactlyWhatTheWalletHolds() throws Exception {
        UUID employee = testData.employeeWithWallet(100_00);
        int threads = 12;
        CyclicBarrier start = new CyclicBarrier(threads);
        List<Future<Spend>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return spends.authorize(employee, merchant, 10_00, key());
                }));
            }
            long authorized = 0;
            for (Future<Spend> result : results) {
                if (result.get().status() == SpendStatus.AUTHORIZED) {
                    authorized++;
                }
            }
            assertThat(authorized).isEqualTo(10);
        }
        assertThat(wallet(employee)).isZero();
        assertThat(ledger.balanceOf(AccountType.EMPLOYEE_HOLD, employee)).isEqualTo(100_00);
    }

    @Test
    void spendingWorksOverHttpAndErrorsAreProblemDetails() {
        UUID employee = testData.employeeWithWallet(100_00);

        var authorized = http.postForEntity("/employees/" + employee + "/spends",
                Map.of("merchantId", merchant, "amountMinor", 10_00, "idempotencyKey", key()), Spend.class);
        assertThat(authorized.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var capture = http.postForEntity("/spends/" + authorized.getBody().id() + "/capture",
                Map.of("amountMinor", 10_00), Spend.class);
        assertThat(capture.getBody().status()).isEqualTo(SpendStatus.CAPTURED);

        var overRefund = http.postForEntity("/spends/" + authorized.getBody().id() + "/refunds",
                Map.of("amountMinor", 10_01), ProblemDetail.class);
        assertThat(overRefund.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        var unknownEmployee = http.postForEntity("/employees/" + UUID.randomUUID() + "/spends",
                Map.of("merchantId", merchant, "amountMinor", 10_00, "idempotencyKey", key()), ProblemDetail.class);
        assertThat(unknownEmployee.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private long wallet(UUID employee) {
        return ledger.balanceOf(AccountType.EMPLOYEE_WALLET, employee);
    }

    private static String key() {
        return "key-" + UUID.randomUUID();
    }
}
