-- Module 8 Part A: delivery settings, delivery areas and calendar closures (public holidays, owner-blocked dates).
-- No business values are seeded except the rule-book defaults (3 working-day lead time, Saturdays open,
-- customized cakes nearby-only). Areas, charges and holiday dates are entered by the owner.

create table delivery_settings (
    id                          smallint      not null,
    min_lead_working_days       integer       not null default 3,
    saturday_deliveries         boolean       not null default true,
    booking_horizon_days        integer       not null default 90,
    nearby_only_category_slugs  varchar(500)  not null default 'customized-cakes',
    created_at                  timestamptz   not null,
    updated_at                  timestamptz   not null,
    created_by                  varchar(100)  not null,
    updated_by                  varchar(100)  not null,
    version                     bigint        not null default 0,
    constraint pk_delivery_settings primary key (id),
    constraint ck_delivery_settings_single check (id = 1),
    constraint ck_delivery_settings_lead check (min_lead_working_days between 1 and 30),
    constraint ck_delivery_settings_horizon check (booking_horizon_days between 14 and 365)
);

insert into delivery_settings (id, created_at, updated_at, created_by, updated_by)
values (1, now(), now(), 'system', 'system');

create table delivery_areas (
    id                      bigint generated always as identity,
    name                    varchar(120)   not null,
    district                varchar(60)    not null,
    town                    varchar(80),
    delivery_charge         numeric(12,2)  not null,
    cake_delivery_allowed   boolean        not null default false,
    extra_lead_working_days integer        not null default 0,
    active                  boolean        not null default true,
    notes                   varchar(300),
    dev_fixture             boolean        not null default false,
    created_at              timestamptz    not null,
    updated_at              timestamptz    not null,
    created_by              varchar(100)   not null,
    updated_by              varchar(100)   not null,
    version                 bigint         not null default 0,
    constraint pk_delivery_areas primary key (id),
    constraint ck_delivery_areas_charge check (delivery_charge >= 0),
    constraint ck_delivery_areas_extra_lead check (extra_lead_working_days between 0 and 30)
);
create unique index uq_delivery_areas_place on delivery_areas (lower(district), lower(coalesce(town, '')));

create table delivery_blocked_dates (
    id            bigint generated always as identity,
    blocked_date  date          not null,
    type          varchar(20)   not null,
    reason        varchar(160)  not null,
    dev_fixture   boolean       not null default false,
    created_at    timestamptz   not null,
    updated_at    timestamptz   not null,
    created_by    varchar(100)  not null,
    updated_by    varchar(100)  not null,
    version       bigint        not null default 0,
    constraint pk_delivery_blocked_dates primary key (id),
    constraint uq_delivery_blocked_dates_date unique (blocked_date),
    constraint ck_delivery_blocked_dates_type check (type in ('PUBLIC_HOLIDAY', 'SHOP_CLOSURE'))
);
