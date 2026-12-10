create table rollouts (
    id                    serial primary key,
    candidate_version     int         not null references rule_versions (version),
    live_version_at_start int         not null references rule_versions (version),
    percentage            int         not null check (percentage between 0 and 100),
    mode                  varchar(20) not null,
    salt                  varchar(50) not null,
    active                boolean     not null,
    created_at            timestamptz not null default now(),
    ended_at              timestamptz
);

-- at most one active rollout
create unique index rollouts_one_active on rollouts (active) where active;

alter table allocation_batches
    add column shadow_rollout_id int references rollouts (id),
    add column shadow_version    int references rule_versions (version);

-- One row per line compared in shadow mode; difference is null when both rules agree.
create table shadow_results (
    rollout_id       int          not null references rollouts (id),
    batch_id         varchar(100) not null,
    line_no          int          not null,
    employer_id      uuid         not null,
    employee_id      uuid         not null,
    category         varchar(30)  not null,
    amount_minor     bigint       not null,
    difference       varchar(40),
    live_reason      varchar(50),
    candidate_reason varchar(50),
    recorded_at      timestamptz  not null default now(),
    primary key (rollout_id, batch_id, line_no)
);
