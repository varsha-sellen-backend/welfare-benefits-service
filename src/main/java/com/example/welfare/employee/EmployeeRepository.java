package com.example.welfare.employee;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class EmployeeRepository {

    private final JdbcClient jdbc;

    EmployeeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns empty if this employer already enrolled someone with this fiscal code. */
    Optional<UUID> insert(UUID employerId, EnrolmentService.EmployeeRow row, String fiscalCode) {
        return jdbc.sql("""
                        insert into employees (id, employer_id, external_ref, fiscal_code, first_name, last_name, email)
                        values (:id, :employer, :ref, :fiscal, :first, :last, :email)
                        on conflict (employer_id, fiscal_code) do nothing returning id""")
                .param("id", UUID.randomUUID())
                .param("employer", employerId)
                .param("ref", row.externalRef())
                .param("fiscal", fiscalCode)
                .param("first", row.firstName().strip())
                .param("last", row.lastName().strip())
                .param("email", row.email().strip().toLowerCase())
                .query(UUID.class)
                .optional();
    }

    boolean exists(UUID employeeId) {
        return jdbc.sql("select exists (select 1 from employees where id = :id)")
                .param("id", employeeId)
                .query(Boolean.class)
                .single();
    }

    boolean isEnrolled(UUID employerId, UUID employeeId) {
        return jdbc.sql("select exists (select 1 from employees where id = :id and employer_id = :employer)")
                .param("id", employeeId)
                .param("employer", employerId)
                .query(Boolean.class)
                .single();
    }
}
