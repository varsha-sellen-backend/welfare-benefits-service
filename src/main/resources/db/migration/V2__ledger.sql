-- Double-entry ledger. All amounts are integer minor units (cents).
create table accounts (
    id            uuid primary key,
    type          varchar(40) not null,
    owner_id      uuid        not null,
    balance_minor bigint      not null default 0,
    version       bigint      not null default 0,
    created_at    timestamptz not null default now(),
    unique (type, owner_id),
    -- only the employer contribution account (where money enters) may be negative
    constraint balance_not_negative check (balance_minor >= 0 or type = 'EMPLOYER_CONTRIBUTION')
);

create table journal_transactions (
    id         uuid primary key,
    reference  varchar(200) not null unique,
    kind       varchar(40)  not null,
    created_at timestamptz  not null default now()
);

create table postings (
    id             bigserial primary key,
    transaction_id uuid   not null references journal_transactions (id),
    account_id     uuid   not null references accounts (id),
    amount_minor   bigint not null check (amount_minor <> 0)
);

create index postings_account_idx on postings (account_id);
create index postings_transaction_idx on postings (transaction_id);
