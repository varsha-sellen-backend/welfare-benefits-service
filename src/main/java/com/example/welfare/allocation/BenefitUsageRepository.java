package com.example.welfare.allocation;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.example.welfare.rules.Usage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Running totals of what each employee was allocated per benefit year: one row per category and one
 * '_YEAR' row for the yearly total. Rows are locked while a line is checked, so two batches for the same
 * employee cannot both pass a cap that only one of them fits under.
 */
@Repository
class BenefitUsageRepository {

    private static final String YEAR_TOTAL = "_YEAR";

    private final JdbcClient jdbc;

    BenefitUsageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Usage lockAndRead(UUID employeeId, int year, BenefitCategory category) {
        jdbc.sql("""
                        insert into employee_benefit_usage (employee_id, benefit_year, category)
                        values (:e, :y, :c), (:e, :y, :total)
                        on conflict do nothing""")
                .param("e", employeeId)
                .param("y", year)
                .param("c", category.name())
                .param("total", YEAR_TOTAL)
                .update();
        Map<String, Long> totals = jdbc.sql("""
                        select category, total_minor from employee_benefit_usage
                        where employee_id = :e and benefit_year = :y and category in (:c, :total)
                        order by category
                        for update""")
                .param("e", employeeId)
                .param("y", year)
                .param("c", category.name())
                .param("total", YEAR_TOTAL)
                .query((rs, n) -> Map.entry(rs.getString("category"), rs.getLong("total_minor")))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Usage(totals.get(YEAR_TOTAL), totals.get(category.name()));
    }

    void add(UUID employeeId, int year, BenefitCategory category, long amountMinor) {
        jdbc.sql("""
                        update employee_benefit_usage set total_minor = total_minor + :amount
                        where employee_id = :e and benefit_year = :y and category in (:c, :total)""")
                .param("amount", amountMinor)
                .param("e", employeeId)
                .param("y", year)
                .param("c", category.name())
                .param("total", YEAR_TOTAL)
                .update();
    }
}
