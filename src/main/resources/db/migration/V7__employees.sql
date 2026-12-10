create table employees (
    id           uuid primary key,
    employer_id  uuid         not null references employers (id),
    external_ref varchar(100),
    fiscal_code  varchar(16)  not null,
    first_name   varchar(100) not null,
    last_name    varchar(100) not null,
    email        varchar(200) not null,
    enrolled_at  timestamptz  not null default now(),
    constraint employees_unique_per_employer unique (employer_id, fiscal_code)
);
