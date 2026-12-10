package com.example.welfare.spending;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SpendRepository {

    record SpendRow(Spend spend, long version) {
    }

    private final JdbcClient jdbc;

    SpendRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns false if a spend with this idempotency key already exists. */
    boolean insert(UUID id, UUID employeeId, UUID merchantId, long amountMinor, String idempotencyKey) {
        return jdbc.sql("""
                        insert into spends (id, employee_id, merchant_id, idempotency_key, status, authorized_minor)
                        values (:id, :employee, :merchant, :key, 'AUTHORIZED', :amount)
                        on conflict (idempotency_key) do nothing""")
                .param("id", id)
                .param("employee", employeeId)
                .param("merchant", merchantId)
                .param("key", idempotencyKey)
                .param("amount", amountMinor)
                .update() == 1;
    }

    Optional<SpendRow> find(UUID id) {
        return jdbc.sql("select * from spends where id = :id").param("id", id)
                .query(SpendRepository::row).optional();
    }

    Optional<SpendRow> findByKey(String idempotencyKey) {
        return jdbc.sql("select * from spends where idempotency_key = :key").param("key", idempotencyKey)
                .query(SpendRepository::row).optional();
    }

    /** Compare-and-set on the version column; false means another request changed the spend first. */
    boolean update(UUID id, long expectedVersion, SpendStatus status, long captured, long refunded, String declineReason) {
        return jdbc.sql("""
                        update spends set status = :status, captured_minor = :captured, refunded_minor = :refunded,
                            decline_reason = :reason, version = version + 1, updated_at = now()
                        where id = :id and version = :version""")
                .param("status", status.name())
                .param("captured", captured)
                .param("refunded", refunded)
                .param("reason", declineReason)
                .param("id", id)
                .param("version", expectedVersion)
                .update() == 1;
    }

    private static SpendRow row(ResultSet rs, int n) throws SQLException {
        return new SpendRow(new Spend(rs.getObject("id", UUID.class), rs.getObject("employee_id", UUID.class),
                rs.getObject("merchant_id", UUID.class), SpendStatus.valueOf(rs.getString("status")),
                rs.getLong("authorized_minor"), rs.getLong("captured_minor"), rs.getLong("refunded_minor"),
                rs.getString("decline_reason")), rs.getLong("version"));
    }
}
