create table outbox_events (
    id           bigserial primary key,
    event_id     uuid         not null unique,
    event_type   varchar(50)  not null,
    topic        varchar(100) not null,
    message_key  varchar(100) not null,
    payload      jsonb        not null,
    created_at   timestamptz  not null default now(),
    published_at timestamptz
);

create index outbox_unpublished_idx on outbox_events (id) where published_at is null;

create table reconciliation_runs (
    id                   bigserial primary key,
    started_at           timestamptz not null,
    finished_at          timestamptz not null,
    status               varchar(20) not null,
    accounts_checked     bigint      not null,
    transactions_checked bigint      not null,
    discrepancies        jsonb       not null
);

-- the reconciliation joins lines to their ledger transaction by reference
create index journal_transactions_kind_idx on journal_transactions (kind);
