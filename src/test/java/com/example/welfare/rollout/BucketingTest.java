package com.example.welfare.rollout;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class BucketingTest {

    @Test
    void sameEmployerAndSaltAlwaysGetTheSameBucket() {
        UUID employer = UUID.fromString("7d0a6b1e-0c1f-4b8a-9f4e-1a2b3c4d5e6f");
        int bucket = Bucketing.bucket("rollout-1", employer);
        IntStream.range(0, 100).forEach(i -> assertThat(Bucketing.bucket("rollout-1", employer)).isEqualTo(bucket));
        assertThat(bucket).isBetween(0, 99);
    }

    @Test
    void raisingThePercentageNeverRemovesAnEmployer() {
        for (int i = 0; i < 1_000; i++) {
            UUID employer = UUID.randomUUID();
            for (int percentage = 0; percentage < 100; percentage++) {
                if (Bucketing.included("salt", employer, percentage)) {
                    assertThat(Bucketing.included("salt", employer, percentage + 1)).isTrue();
                }
            }
        }
    }

    @Test
    void zeroPercentIncludesNobodyAndHundredIncludesEveryone() {
        for (int i = 0; i < 1_000; i++) {
            UUID employer = UUID.randomUUID();
            assertThat(Bucketing.included("salt", employer, 0)).isFalse();
            assertThat(Bucketing.included("salt", employer, 100)).isTrue();
        }
    }

    @Test
    void bucketsAreSpreadEvenly() {
        int employers = 20_000;
        long included = IntStream.range(0, employers)
                .filter(i -> Bucketing.included("salt", UUID.randomUUID(), 30))
                .count();
        assertThat((double) included / employers).isBetween(0.28, 0.32);
    }

    @Test
    void differentSaltsGiveIndependentBuckets() {
        long same = IntStream.range(0, 1_000)
                .mapToObj(i -> UUID.randomUUID())
                .filter(e -> Bucketing.bucket("a", e) == Bucketing.bucket("b", e))
                .count();
        assertThat(same).isLessThan(50);
    }
}
