package com.example.welfare.employer;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class EmployerRepository {

    private final JdbcClient jdbc;

    EmployerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns empty if the VAT number is already registered (unique index, safe under concurrency). */
    Optional<UUID> insert(String legalName, String vatNumber) {
        return jdbc.sql("""
                        insert into employers (id, legal_name, vat_number, status) values (:id, :name, :vat, 'PENDING')
                        on conflict (vat_number) do nothing returning id""")
                .param("id", UUID.randomUUID())
                .param("name", legalName)
                .param("vat", vatNumber)
                .query(UUID.class)
                .optional();
    }

    Optional<Employer> find(UUID id) {
        return jdbc.sql("select * from employers where id = :id").param("id", id)
                .query(EmployerRepository::employer).optional();
    }

    Optional<Employer> findByVat(String vatNumber) {
        return jdbc.sql("select * from employers where vat_number = :vat").param("vat", vatNumber)
                .query(EmployerRepository::employer).optional();
    }

    List<UUID> pendingIds(int limit) {
        return jdbc.sql("select id from employers where status = 'PENDING' order by created_at limit :limit")
                .param("limit", limit).query(UUID.class).list();
    }

    /** Moves a PENDING employer to a final status. Returns false if it was no longer PENDING. */
    boolean completeVerification(UUID id, EmployerStatus status) {
        return jdbc.sql("""
                        update employers set status = :status, verified_at = now()
                        where id = :id and status = 'PENDING'""")
                .param("status", status.name()).param("id", id).update() == 1;
    }

    private static Employer employer(ResultSet rs, int n) throws SQLException {
        return new Employer(rs.getObject("id", UUID.class), rs.getString("legal_name"), rs.getString("vat_number"),
                EmployerStatus.valueOf(rs.getString("status")), rs.getObject("created_at", java.time.OffsetDateTime.class).toInstant());
    }
}
