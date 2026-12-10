create table spends (
    id               uuid primary key,
    employee_id      uuid         not null references employees (id),
    merchant_id      uuid         not null,
    idempotency_key  varchar(100) not null unique,
    status           varchar(30)  not null,
    authorized_minor bigint       not null check (authorized_minor > 0),
    captured_minor   bigint       not null default 0,
    refunded_minor   bigint       not null default 0,
    decline_reason   varchar(50),
    version          bigint       not null default 0,
    created_at       timestamptz  not null default now(),
    updated_at       timestamptz  not null default now(),
    constraint spends_amounts check (captured_minor <= authorized_minor and refunded_minor <= captured_minor)
);

create index spends_employee_idx on spends (employee_id);
