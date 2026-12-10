create table employers (
    id          uuid primary key,
    legal_name  varchar(200) not null,
    vat_number  varchar(20)  not null,
    status      varchar(20)  not null,
    created_at  timestamptz  not null default now(),
    verified_at timestamptz,
    -- the same VAT number never creates a second employer, even under concurrent requests
    constraint employers_vat_unique unique (vat_number)
);

create index employers_pending_idx on employers (created_at) where status = 'PENDING';
