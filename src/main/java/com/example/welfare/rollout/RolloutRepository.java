package com.example.welfare.rollout;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.example.welfare.allocation.BenefitCategory;
import com.example.welfare.allocation.ReasonCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class RolloutRepository {

    private final JdbcClient jdbc;

    RolloutRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int insert(int candidateVersion, int liveVersion, int percentage, RolloutMode mode) {
        int id = jdbc.sql("""
                        insert into rollouts (candidate_version, live_version_at_start, percentage, mode, salt, active)
                        values (:candidate, :live, :pct, :mode, '', true) returning id""")
                .param("candidate", candidateVersion)
                .param("live", liveVersion)
                .param("pct", percentage)
                .param("mode", mode.name())
                .query(Integer.class)
                .single();
        jdbc.sql("update rollouts set salt = :salt where id = :id").param("salt", "rollout-" + id).param("id", id).update();
        return id;
    }

    Optional<Rollout> find(int id) {
        return jdbc.sql("select * from rollouts where id = :id").param("id", id)
                .query(RolloutRepository::rollout).optional();
    }

    Optional<Rollout> findActive() {
        return jdbc.sql("select * from rollouts where active").query(RolloutRepository::rollout).optional();
    }

    int liveVersionAtStart(int id) {
        return jdbc.sql("select live_version_at_start from rollouts where id = :id").param("id", id)
                .query(Integer.class).single();
    }

    void updatePercentage(int id, int percentage) {
        jdbc.sql("update rollouts set percentage = :pct where id = :id").param("pct", percentage).param("id", id).update();
    }

    void end(int id) {
        jdbc.sql("update rollouts set active = false, ended_at = now() where id = :id").param("id", id).update();
    }

    long countCompared(int rolloutId) {
        return jdbc.sql("select count(*) from shadow_results where rollout_id = :id").param("id", rolloutId)
                .query(Long.class).single();
    }

    Map<DifferenceKind, Long> countDifferences(int rolloutId) {
        Map<DifferenceKind, Long> counts = new EnumMap<>(DifferenceKind.class);
        jdbc.sql("""
                        select difference, count(*) as n from shadow_results
                        where rollout_id = :id and difference is not null group by difference""")
                .param("id", rolloutId)
                .query(rs -> {
                    counts.put(DifferenceKind.valueOf(rs.getString("difference")), rs.getLong("n"));
                });
        return counts;
    }

    List<ShadowSample> samples(int rolloutId, int limit) {
        return jdbc.sql("""
                        select * from shadow_results where rollout_id = :id and difference is not null
                        order by recorded_at, batch_id, line_no limit :limit""")
                .param("id", rolloutId)
                .param("limit", limit)
                .query((rs, n) -> new ShadowSample(rs.getString("batch_id"), rs.getInt("line_no"),
                        rs.getObject("employer_id", UUID.class), rs.getObject("employee_id", UUID.class),
                        BenefitCategory.valueOf(rs.getString("category")), rs.getLong("amount_minor"),
                        DifferenceKind.valueOf(rs.getString("difference")),
                        reason(rs, "live_reason"), reason(rs, "candidate_reason")))
                .list();
    }

    void insertResult(int rolloutId, ShadowSample sample) {
        jdbc.sql("""
                        insert into shadow_results (rollout_id, batch_id, line_no, employer_id, employee_id, category,
                            amount_minor, difference, live_reason, candidate_reason)
                        values (:rollout, :batch, :line, :employer, :employee, :category, :amount, :difference,
                            :live, :candidate)
                        on conflict do nothing""")
                .param("rollout", rolloutId)
                .param("batch", sample.batchId())
                .param("line", sample.lineNo())
                .param("employer", sample.employerId())
                .param("employee", sample.employeeId())
                .param("category", sample.category().name())
                .param("amount", sample.amountMinor())
                .param("difference", sample.kind() == null ? null : sample.kind().name())
                .param("live", sample.liveReason() == null ? null : sample.liveReason().name())
                .param("candidate", sample.candidateReason() == null ? null : sample.candidateReason().name())
                .update();
    }

    private static ReasonCode reason(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? null : ReasonCode.valueOf(value);
    }

    private static Rollout rollout(ResultSet rs, int n) throws SQLException {
        return new Rollout(rs.getInt("id"), rs.getInt("candidate_version"), rs.getInt("percentage"),
                RolloutMode.valueOf(rs.getString("mode")), rs.getString("salt"), rs.getBoolean("active"));
    }
}
