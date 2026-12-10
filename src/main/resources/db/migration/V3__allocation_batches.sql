create table allocation_batches (
    batch_id     varchar(100) primary key,
    employer_id  uuid         not null,
    content_hash char(64)     not null,
    status       varchar(20)  not null,
    total_lines  int          not null,
    created_at   timestamptz  not null default now(),
    completed_at timestamptz
);

create table allocation_lines (
    batch_id     varchar(100) not null references allocation_batches (batch_id),
    line_no      int          not null,
    employee_id  uuid         not null,
    category     varchar(30)  not null,
    amount_minor bigint       not null check (amount_minor > 0),
    status       varchar(20)  not null,
    reason_code  varchar(50),
    processed_at timestamptz,
    primary key (batch_id, line_no)
);

create index allocation_lines_pending_idx on allocation_lines (batch_id, line_no) where status = 'PENDING';
