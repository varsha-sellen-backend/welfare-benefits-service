package com.example.welfare.allocation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.example.welfare.rollout.RulePlan;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AllocationBatchRepository {

    record BatchRow(String batchId, UUID employerId, String contentHash, BatchStatus status) {
    }

    record PendingLine(String batchId, UUID employerId, int ruleVersion, Integer shadowRolloutId,
                       Integer shadowVersion, int lineNo, UUID employeeId, BenefitCategory category,
                       long amountMinor) {
    }

    private final JdbcClient jdbc;

    AllocationBatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns false if a batch with this id already exists. */
    boolean insertBatch(AllocationBatchRequest request, RulePlan plan) {
        int inserted = jdbc.sql("""
                        insert into allocation_batches
                            (batch_id, employer_id, content_hash, status, total_lines, rule_version,
                             shadow_rollout_id, shadow_version)
                        values (:id, :employer, :hash, 'PROCESSING', :total, :rule, :shadowRollout, :shadowVersion)
                        on conflict (batch_id) do nothing""")
                .param("id", request.batchId())
                .param("employer", request.employerId())
                .param("hash", request.contentHash())
                .param("total", request.lines().size())
                .param("rule", plan.ruleVersion())
                .param("shadowRollout", plan.shadowRolloutId())
                .param("shadowVersion", plan.shadowVersion())
                .update();
        if (inserted == 0) {
            return false;
        }
        int lineNo = 1;
        for (AllocationLine line : request.lines()) {
            jdbc.sql("""
                            insert into allocation_lines (batch_id, line_no, employee_id, category, amount_minor, status)
                            values (:batch, :line, :employee, :category, :amount, 'PENDING')""")
                    .param("batch", request.batchId())
                    .param("line", lineNo++)
                    .param("employee", line.employeeId())
                    .param("category", line.category().name())
                    .param("amount", line.amountMinor())
                    .update();
        }
        return true;
    }

    Optional<BatchRow> findBatch(String batchId) {
        return jdbc.sql("select batch_id, employer_id, content_hash, status from allocation_batches where batch_id = :id")
                .param("id", batchId)
                .query((rs, n) -> new BatchRow(rs.getString("batch_id"), rs.getObject("employer_id", UUID.class),
                        rs.getString("content_hash"), BatchStatus.valueOf(rs.getString("status"))))
                .optional();
    }

    /** Locks the next pending lines so two workers never process the same line at the same time. */
    List<PendingLine> lockPendingLines(String batchId, int limit) {
        return jdbc.sql("""
                        select l.batch_id, b.employer_id, b.rule_version, b.shadow_rollout_id, b.shadow_version, l.line_no, l.employee_id, l.category, l.amount_minor
                        from allocation_lines l join allocation_batches b on b.batch_id = l.batch_id
                        where l.batch_id = :batch and l.status = 'PENDING'
                        order by l.line_no
                        limit :limit
                        for update of l skip locked""")
                .param("batch", batchId)
                .param("limit", limit)
                .query(AllocationBatchRepository::pendingLine)
                .list();
    }

    void markLine(String batchId, int lineNo, LineStatus status, ReasonCode reason) {
        jdbc.sql("""
                        update allocation_lines set status = :status, reason_code = :reason, processed_at = now()
                        where batch_id = :batch and line_no = :line""")
                .param("status", status.name())
                .param("reason", reason == null ? null : reason.name())
                .param("batch", batchId)
                .param("line", lineNo)
                .update();
    }

    boolean hasPendingLines(String batchId) {
        return jdbc.sql("select exists (select 1 from allocation_lines where batch_id = :batch and status = 'PENDING')")
                .param("batch", batchId)
                .query(Boolean.class)
                .single();
    }

    void markCompleted(String batchId) {
        jdbc.sql("update allocation_batches set status = 'COMPLETED', completed_at = now() where batch_id = :id")
                .param("id", batchId)
                .update();
    }

    List<LineResult> lines(String batchId) {
        return jdbc.sql("""
                        select line_no, employee_id, category, amount_minor, status, reason_code
                        from allocation_lines where batch_id = :batch order by line_no""")
                .param("batch", batchId)
                .query((rs, n) -> new LineResult(
                        rs.getInt("line_no"),
                        rs.getObject("employee_id", UUID.class),
                        BenefitCategory.valueOf(rs.getString("category")),
                        rs.getLong("amount_minor"),
                        LineStatus.valueOf(rs.getString("status")),
                        rs.getString("reason_code") == null ? null : ReasonCode.valueOf(rs.getString("reason_code"))))
                .list();
    }

    private static PendingLine pendingLine(ResultSet rs, int n) throws SQLException {
        return new PendingLine(rs.getString("batch_id"), rs.getObject("employer_id", UUID.class),
                rs.getInt("rule_version"), (Integer) rs.getObject("shadow_rollout_id"),
                (Integer) rs.getObject("shadow_version"), rs.getInt("line_no"),
                rs.getObject("employee_id", UUID.class), BenefitCategory.valueOf(rs.getString("category")),
                rs.getLong("amount_minor"));
    }
}
