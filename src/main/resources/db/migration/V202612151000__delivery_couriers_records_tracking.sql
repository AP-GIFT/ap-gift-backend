-- Module 8 Part B: courier services, delivery records, delivery event history and secure order tracking.
-- Delivery status is kept here and never in the order tables; Module 4 receives delivery events through
-- OrderLifecycleService. No courier or business values are seeded.

create table delivery_couriers (
    id                  bigint generated always as identity,
    name                varchar(80)   not null,
    contact_phone       varchar(20),
    tracking_url        varchar(300),
    notes               varchar(300),
    active              boolean       not null default true,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    updated_by          varchar(100)  not null,
    version             bigint        not null default 0,
    constraint pk_delivery_couriers primary key (id)
);
create unique index uq_delivery_couriers_name on delivery_couriers (lower(name));

create table deliveries (
    id                      bigint generated always as identity,
    order_id                bigint        not null,
    order_reference         varchar(30)   not null,
    status                  varchar(30)   not null,
    requested_date          date,
    confirmed_date          date,
    courier_id              bigint,
    courier_name            varchar(80),
    tracking_reference      varchar(80),
    handed_over_at          timestamptz,
    delivered_at            timestamptz,
    courier_cost            numeric(12,2),
    courier_cost_recorded_at timestamptz,
    customer_message        varchar(300),
    internal_note           varchar(500),
    created_at              timestamptz   not null,
    updated_at              timestamptz   not null,
    created_by              varchar(100)  not null,
    updated_by              varchar(100)  not null,
    version                 bigint        not null default 0,
    constraint pk_deliveries primary key (id),
    constraint uq_deliveries_order unique (order_id),
    constraint fk_deliveries_order foreign key (order_id) references orders (id),
    constraint fk_deliveries_courier foreign key (courier_id) references delivery_couriers (id),
    constraint ck_deliveries_status check (status in ('PENDING', 'SCHEDULED', 'HANDED_TO_COURIER', 'IN_TRANSIT',
        'OUT_FOR_DELIVERY', 'DELAYED', 'FAILED_ATTEMPT', 'DELIVERED', 'RETURNED', 'CANCELLED')),
    constraint ck_deliveries_cost check (courier_cost is null or courier_cost >= 0)
);
create index ix_deliveries_status on deliveries (status);
create index ix_deliveries_confirmed_date on deliveries (confirmed_date);

create table delivery_events (
    id                  bigint generated always as identity,
    delivery_id         bigint        not null,
    event_type          varchar(30)   not null,
    from_status         varchar(30),
    to_status           varchar(30),
    customer_visible    boolean       not null default false,
    customer_message    varchar(300),
    internal_note       varchar(500),
    actor_user_id       bigint,
    occurred_at         timestamptz   not null,
    constraint pk_delivery_events primary key (id),
    constraint fk_delivery_events_delivery foreign key (delivery_id) references deliveries (id)
);
create index ix_delivery_events_delivery on delivery_events (delivery_id, occurred_at);

-- One-time codes for public order tracking. The phone typed by the visitor is never stored; only whether it matched
-- the order. Codes are stored as HMACs.
create table tracking_verifications (
    id                  uuid          not null,
    order_reference     varchar(30)   not null,
    order_id            bigint,
    phone_matched       boolean       not null,
    code_hash           varchar(64),
    attempts            integer       not null default 0,
    max_attempts        integer       not null,
    expires_at          timestamptz   not null,
    consumed_at         timestamptz,
    client_ip           varchar(64),
    created_at          timestamptz   not null,
    constraint pk_tracking_verifications primary key (id)
);
create index ix_tracking_verifications_ref on tracking_verifications (order_reference, created_at);

create table tracking_tokens (
    token_hash          varchar(64)   not null,
    order_id            bigint        not null,
    order_reference     varchar(30)   not null,
    expires_at          timestamptz   not null,
    created_at          timestamptz   not null,
    constraint pk_tracking_tokens primary key (token_hash),
    constraint fk_tracking_tokens_order foreign key (order_id) references orders (id)
);
