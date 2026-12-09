-- Module 1 (Accounts and Security, Issue #2): user accounts for customers and the owner.
-- Email and phone are stored already normalized by the application
-- (email: trimmed lower case; phone: Sri Lankan E.164, +94 followed by 9 digits),
-- and the check constraints below reject anything that is not normalized.
create table users (
    id              bigint generated always as identity,
    full_name       varchar(100) not null,
    email           varchar(254) not null,
    phone           varchar(16)  not null,
    password_hash   varchar(100) not null,
    role            varchar(20)  not null,
    status          varchar(20)  not null default 'ACTIVE',
    phone_verified  boolean      not null default false,
    created_at      timestamptz  not null,
    updated_at      timestamptz  not null,
    created_by      varchar(100) not null,
    updated_by      varchar(100) not null,
    version         bigint       not null default 0,
    constraint pk_users primary key (id),
    constraint uq_users_email unique (email),
    constraint uq_users_phone unique (phone),
    constraint ck_users_role check (role in ('CUSTOMER', 'OWNER')),
    constraint ck_users_status check (status in ('ACTIVE', 'DISABLED')),
    constraint ck_users_full_name_not_blank check (btrim(full_name) <> ''),
    constraint ck_users_email_normalized check (email = lower(btrim(email)) and position('@' in email) > 1),
    constraint ck_users_phone_normalized check (phone ~ '^\+94[1-9][0-9]{8}$')
);

-- Single-owner shop: at most one OWNER account can exist.
create unique index uq_users_single_owner on users (role) where role = 'OWNER';
