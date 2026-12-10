package com.example.welfare.reconciliation;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The invariant checks, each a single SQL query over the whole ledger. */
@Component
class ReconciliationChecks {

    private static final int LIMIT_PER_CHECK = 100;

    private final JdbcClient jdbc;

    ReconciliationChecks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Discrepancy> all() {
        List<Discrepancy> found = new ArrayList<>();
        long sum = jdbc.sql("select coalesce(sum(balance_minor), 0) from accounts").query(Long.class).single();
        if (sum != 0) {
            found.add(new Discrepancy(DiscrepancyType.LEDGER_NOT_ZERO_SUM, "ledger",
                    "Sum of all account balances is " + sum));
        }
        found.addAll(query(DiscrepancyType.ACCOUNT_BALANCE_MISMATCH, """
                select a.id::text as subject,
                       'stored ' || a.balance_minor || ', postings ' || coalesce(p.total, 0) as detail
                from accounts a
                left join (select account_id, sum(amount_minor) as total from postings group by account_id) p
                       on p.account_id = a.id
                where a.balance_minor <> coalesce(p.total, 0)"""));
        found.addAll(query(DiscrepancyType.UNBALANCED_TRANSACTION, """
                select t.id::text as subject, t.reference || ' sums to ' || sum(p.amount_minor) as detail
                from journal_transactions t join postings p on p.transaction_id = t.id
                group by t.id, t.reference having sum(p.amount_minor) <> 0"""));
        found.addAll(query(DiscrepancyType.NEGATIVE_BALANCE, """
                select id::text as subject, type || ' balance ' || balance_minor as detail
                from accounts where balance_minor < 0 and type <> 'EMPLOYER_CONTRIBUTION'"""));
        found.addAll(query(DiscrepancyType.APPLIED_LINE_WITHOUT_LEDGER_ENTRY, """
                select l.batch_id || ':' || l.line_no as subject, 'no journal transaction alloc:' || l.batch_id
                       || ':' || l.line_no as detail
                from allocation_lines l
                left join journal_transactions t on t.reference = 'alloc:' || l.batch_id || ':' || l.line_no
                where l.status = 'APPLIED' and t.id is null"""));
        found.addAll(query(DiscrepancyType.USAGE_TOTAL_MISMATCH, """
                with applied as (
                    select employee_id,
                           extract(year from processed_at at time zone 'Europe/Rome')::int as benefit_year,
                           sum(amount_minor) as total
                    from allocation_lines where status = 'APPLIED' group by 1, 2)
                select coalesce(u.employee_id, a.employee_id)::text || '/' || coalesce(u.benefit_year, a.benefit_year)
                           as subject,
                       'usage ' || coalesce(u.total_minor, 0) || ', applied lines ' || coalesce(a.total, 0) as detail
                from (select * from employee_benefit_usage where category = '_YEAR') u
                full join applied a on a.employee_id = u.employee_id and a.benefit_year = u.benefit_year
                where coalesce(u.total_minor, 0) <> coalesce(a.total, 0)"""));
        return found;
    }

    long countAccounts() {
        return jdbc.sql("select count(*) from accounts").query(Long.class).single();
    }

    long countTransactions() {
        return jdbc.sql("select count(*) from journal_transactions").query(Long.class).single();
    }

    private List<Discrepancy> query(DiscrepancyType type, String sql) {
        return jdbc.sql(sql + " limit " + LIMIT_PER_CHECK)
                .query((rs, n) -> new Discrepancy(type, rs.getString("subject"), rs.getString("detail")))
                .list();
    }
}
