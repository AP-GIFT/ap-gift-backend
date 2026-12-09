-- Module 1: saved delivery addresses of customers. Orders (Module 4) copy the address into their
-- own snapshot, so deleting a saved address never changes an existing order.
create table customer_addresses (
    id               bigint generated always as identity,
    user_id          bigint        not null,
    label            varchar(40)   not null,
    recipient_name   varchar(100)  not null,
    recipient_phone  varchar(16)   not null,
    address_line1    varchar(200)  not null,
    address_line2    varchar(200),
    city             varchar(100)  not null,
    district         varchar(60)   not null,
    postal_code      varchar(10),
    delivery_notes   varchar(300),
    is_default       boolean       not null default false,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    created_by       varchar(100)  not null,
    updated_by       varchar(100)  not null,
    version          bigint        not null default 0,
    constraint pk_customer_addresses primary key (id),
    constraint fk_customer_addresses_user_id foreign key (user_id) references users (id) on delete cascade,
    constraint ck_customer_addresses_recipient_phone check (recipient_phone ~ '^\+94[1-9][0-9]{8}$'),
    constraint ck_customer_addresses_required_not_blank check (
        btrim(label) <> '' and btrim(recipient_name) <> '' and btrim(address_line1) <> ''
        and btrim(city) <> '' and btrim(district) <> '')
);
create index ix_customer_addresses_user_id on customer_addresses (user_id);
-- At most one default address per customer.
create unique index uq_customer_addresses_default on customer_addresses (user_id) where is_default;
