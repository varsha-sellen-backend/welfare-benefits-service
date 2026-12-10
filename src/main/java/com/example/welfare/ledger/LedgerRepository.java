package com.example.welfare.ledger;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class LedgerRepository {

    record AccountRow(UUID id, AccountType type, long balanceMinor, long version) {
    }

    private final JdbcClient jdbc;

    LedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID openAccount(AccountType type, UUID ownerId) {
        jdbc.sql("""
                        insert into accounts (id, type, owner_id) values (:id, :type, :owner)
                        on conflict (type, owner_id) do nothing""")
                .param("id", UUID.randomUUID())
                .param("type", type.name())
                .param("owner", ownerId)
                .update();
        return findAccountId(type, ownerId).orElseThrow();
    }

    Optional<UUID> findAccountId(AccountType type, UUID ownerId) {
        return jdbc.sql("select id from accounts where type = :type and owner_id = :owner")
                .param("type", type.name())
                .param("owner", ownerId)
                .query(UUID.class)
                .optional();
    }

    AccountRow load(UUID accountId) {
        return jdbc.sql("select id, type, balance_minor, version from accounts where id = :id")
                .param("id", accountId)
                .query((rs, n) -> new AccountRow(
                        rs.getObject("id", UUID.class),
                        AccountType.valueOf(rs.getString("type")),
                        rs.getLong("balance_minor"),
                        rs.getLong("version")))
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Unknown account " + accountId));
    }

    /** Compare-and-set on the version column. Returns false if another transaction changed the account first. */
    boolean updateBalance(UUID accountId, long expectedVersion, long newBalance) {
        return jdbc.sql("""
                        update accounts set balance_minor = :balance, version = version + 1
                        where id = :id and version = :version""")
                .param("balance", newBalance)
                .param("id", accountId)
                .param("version", expectedVersion)
                .update() == 1;
    }

    /** Inserts the transaction header. Returns empty if the reference already exists. */
    Optional<UUID> insertTransaction(String reference, String kind) {
        return jdbc.sql("""
                        insert into journal_transactions (id, reference, kind) values (:id, :ref, :kind)
                        on conflict (reference) do nothing returning id""")
                .param("id", UUID.randomUUID())
                .param("ref", reference)
                .param("kind", kind)
                .query(UUID.class)
                .optional();
    }

    Optional<UUID> findTransaction(String reference) {
        return jdbc.sql("select id from journal_transactions where reference = :ref")
                .param("ref", reference)
                .query(UUID.class)
                .optional();
    }

    void insertPosting(UUID transactionId, Posting posting) {
        jdbc.sql("""
                        insert into postings (transaction_id, account_id, amount_minor)
                        values (:tx, :account, :amount)""")
                .param("tx", transactionId)
                .param("account", posting.accountId())
                .param("amount", posting.amountMinor())
                .update();
    }

    long balanceOf(AccountType type, UUID ownerId) {
        return jdbc.sql("select balance_minor from accounts where type = :type and owner_id = :owner")
                .param("type", type.name())
                .param("owner", ownerId)
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    long sumOfAllBalances() {
        return jdbc.sql("select coalesce(sum(balance_minor), 0) from accounts").query(Long.class).single();
    }
}
