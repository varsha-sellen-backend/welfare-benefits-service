-- Versioned benefit rules. Versions are immutable; rule_live points at the one in force.
create table rule_versions (
    version          serial primary key,
    yearly_cap_minor bigint      not null check (yearly_cap_minor > 0),
    created_at       timestamptz not null default now()
);

create table rule_category_caps (
    version   int         not null references rule_versions (version),
    category  varchar(30) not null,
    cap_minor bigint      not null check (cap_minor > 0),
    primary key (version, category)
);

create table rule_live (
    singleton    boolean primary key default true check (singleton),
    version      int         not null references rule_versions (version),
    activated_at timestamptz not null default now()
);

-- Example caps only (not tax advice): 3,000.00 per year; 1,200.00 meal, 1,000.00 transport, 800.00 wellness.
insert into rule_versions (yearly_cap_minor) values (300000);
insert into rule_category_caps (version, category, cap_minor) values
    (1, 'MEAL', 120000), (1, 'TRANSPORT', 100000), (1, 'WELLNESS', 80000);
insert into rule_live (version) values (1);

alter table allocation_batches add column rule_version int not null references rule_versions (version);

create table employee_benefit_usage (
    employee_id  uuid        not null,
    benefit_year int         not null,
    category     varchar(30) not null, -- a benefit category, or '_YEAR' for the yearly total
    total_minor  bigint      not null default 0 check (total_minor >= 0),
    primary key (employee_id, benefit_year, category)
);
