-- Module 4 (orders): checkout requests, orders, immutable item snapshots, status history and internal notes.
-- Owned exclusively by com.apgift.orders. Other modules read orders only through com.apgift.orders.api.

create sequence order_reference_seq start with 1 increment by 1;

create table orders (
    id                          bigint generated always as identity,
    reference                   varchar(40)    not null,
    checkout_id                 uuid           not null,
    order_type                  varchar(20)    not null,
    status                      varchar(40)    not null,
    customer_id                 bigint         not null,
    customer_name               varchar(120)   not null,
    customer_phone              varchar(30)    not null,
    customer_email              varchar(254),
    recipient_is_customer       boolean        not null default false,
    recipient_name              varchar(120)   not null,
    recipient_phone             varchar(30)    not null,
    gift_message                varchar(250),
    address_id                  bigint,
    address_line1               varchar(200)   not null,
    address_line2               varchar(200),
    city                        varchar(100)   not null,
    district                    varchar(100)   not null,
    postal_code                 varchar(20),
    delivery_instructions       varchar(500),
    delivery_area_id            bigint,
    delivery_area_name          varchar(120),
    delivery_charge             numeric(12,2),
    requested_delivery_date     date           not null,
    confirmed_delivery_date     date,
    payment_method              varchar(20)    not null,
    items_subtotal              numeric(12,2),
    known_items_subtotal        numeric(12,2),
    total                       numeric(12,2),
    currency                    varchar(3)     not null default 'LKR',
    quotation_required          boolean        not null default false,
    quotation_reference         varchar(60),
    design_approval_required    boolean        not null default false,
    stock_reserved              boolean        not null default false,
    stock_issued                boolean        not null default false,
    placed_at                   timestamptz    not null,
    confirmed_at                timestamptz,
    dispatched_at               timestamptz,
    completed_at                timestamptz,
    closed_at                   timestamptz,
    closed_reason               varchar(500),
    created_at                  timestamptz    not null,
    updated_at                  timestamptz    not null,
    created_by                  varchar(100)   not null,
    updated_by                  varchar(100)   not null,
    version                     bigint         not null default 0,
    constraint pk_orders primary key (id),
    constraint uq_orders_reference unique (reference),
    constraint fk_orders_customer_id foreign key (customer_id) references users (id),
    constraint ck_orders_type check (order_type in ('STANDARD', 'CUSTOM')),
    constraint ck_orders_status check (status in ('SUBMITTED', 'UNDER_REVIEW', 'AWAITING_CUSTOMER_ACCEPTANCE',
        'CONFIRMED', 'PREPARING', 'READY_FOR_DISPATCH', 'DISPATCHED', 'COMPLETED', 'CANCELLED', 'DECLINED')),
    constraint ck_orders_standard_status check (order_type = 'CUSTOM'
        or status not in ('SUBMITTED', 'UNDER_REVIEW', 'AWAITING_CUSTOMER_ACCEPTANCE', 'DECLINED')),
    constraint ck_orders_payment_method check (payment_method in ('COD', 'BANK_TRANSFER')),
    constraint ck_orders_money check ((delivery_charge is null or delivery_charge >= 0)
        and (items_subtotal is null or items_subtotal >= 0)
        and (known_items_subtotal is null or known_items_subtotal >= 0)
        and (total is null or total >= 0)),
    constraint ck_orders_standard_total check (order_type = 'CUSTOM' or total is not null),
    constraint ck_orders_confirmed_total check (status in ('SUBMITTED', 'UNDER_REVIEW',
        'AWAITING_CUSTOMER_ACCEPTANCE', 'DECLINED') or (status = 'CANCELLED' and confirmed_at is null)
        or total is not null),
    constraint ck_orders_issue check (not stock_issued or stock_reserved)
);
create index ix_orders_customer_id on orders (customer_id, placed_at desc);
create index ix_orders_status on orders (status);
create index ix_orders_placed_at on orders (placed_at desc);
create index ix_orders_checkout_id on orders (checkout_id);

create table order_items (
    id                  bigint generated always as identity,
    order_id            bigint         not null,
    line_number         int            not null,
    item_reference      varchar(60)    not null,
    item_type           varchar(30)    not null,
    cart_item_id        bigint,
    product_id          bigint,
    variant_id          bigint,
    sku                 varchar(40),
    title               varchar(200)   not null,
    product_name        varchar(160),
    variant_label       varchar(120),
    size                varchar(60),
    color               varchar(60),
    category_name       varchar(120),
    image_url           varchar(500),
    pricing_mode        varchar(30),
    quantity            int            not null,
    unit_price          numeric(12,2),
    line_total          numeric(12,2),
    pending_charges     varchar(1000),
    details             varchar(4000),
    design_required     boolean        not null default false,
    constraint pk_order_items primary key (id),
    constraint fk_order_items_order_id foreign key (order_id) references orders (id),
    constraint uq_order_items_item_reference unique (item_reference),
    constraint uq_order_items_line unique (order_id, line_number),
    constraint ck_order_items_type check (item_type in ('PRODUCT', 'CUSTOMIZED_PRODUCT', 'QUOTATION_PRODUCT',
        'GIFT_BOX', 'SPECIAL_REQUEST')),
    constraint ck_order_items_quantity check (quantity > 0),
    constraint ck_order_items_money check ((unit_price is null or unit_price >= 0)
        and (line_total is null or line_total >= 0))
);
create index ix_order_items_order_id on order_items (order_id);

-- Gift box contents and special items inside a custom request item (snapshot).
create table order_item_components (
    id              bigint generated always as identity,
    order_item_id   bigint         not null,
    position        int            not null,
    component_type  varchar(20)    not null,
    product_id      bigint,
    variant_id      bigint,
    sku             varchar(40),
    name            varchar(200)   not null,
    variant_label   varchar(120),
    quantity        int            not null,
    unit_price      numeric(12,2),
    line_total      numeric(12,2),
    details         varchar(2000),
    constraint pk_order_item_components primary key (id),
    constraint fk_order_item_components_order_item_id foreign key (order_item_id) references order_items (id),
    constraint ck_order_item_components_type check (component_type in ('PRODUCT', 'SPECIAL_ITEM')),
    constraint ck_order_item_components_quantity check (quantity > 0)
);
create index ix_order_item_components_order_item_id on order_item_components (order_item_id);

-- Customization values and gift box personalization (snapshot). file_id points at PRIVATE stored files.
create table order_item_customizations (
    id              bigint generated always as identity,
    order_item_id   bigint         not null,
    position        int            not null,
    field_key       varchar(60)    not null,
    label           varchar(120)   not null,
    field_type      varchar(30)    not null,
    value           varchar(2000),
    file_id         uuid,
    file_name       varchar(255),
    constraint pk_order_item_customizations primary key (id),
    constraint fk_order_item_customizations_order_item_id foreign key (order_item_id) references order_items (id)
);
create index ix_order_item_customizations_order_item_id on order_item_customizations (order_item_id);

create table order_status_history (
    id              bigint generated always as identity,
    order_id        bigint         not null,
    from_status     varchar(40),
    to_status       varchar(40)    not null,
    note            varchar(1000),
    customer_visible boolean       not null default true,
    actor_type      varchar(20)    not null,
    actor_id        bigint,
    created_at      timestamptz    not null,
    constraint pk_order_status_history primary key (id),
    constraint fk_order_status_history_order_id foreign key (order_id) references orders (id),
    constraint ck_order_status_history_actor check (actor_type in ('CUSTOMER', 'OWNER', 'SYSTEM'))
);
create index ix_order_status_history_order_id on order_status_history (order_id, created_at);

create table order_notes (
    id              bigint generated always as identity,
    order_id        bigint         not null,
    note            varchar(2000)  not null,
    author_id       bigint         not null,
    created_at      timestamptz    not null,
    constraint pk_order_notes primary key (id),
    constraint fk_order_notes_order_id foreign key (order_id) references orders (id)
);
create index ix_order_notes_order_id on order_notes (order_id, created_at);

-- One row per customer Idempotency-Key. Committed together with the orders it produced, so a failed checkout
-- leaves nothing behind and a repeated request returns the same references.
create table checkout_requests (
    id                  bigint generated always as identity,
    customer_id         bigint         not null,
    idempotency_key     varchar(100)   not null,
    request_hash        varchar(64)    not null,
    checkout_id         uuid           not null,
    standard_reference  varchar(40),
    custom_reference    varchar(40),
    completed           boolean        not null default false,
    created_at          timestamptz    not null,
    constraint pk_checkout_requests primary key (id),
    constraint uq_checkout_requests_key unique (customer_id, idempotency_key),
    constraint fk_checkout_requests_customer_id foreign key (customer_id) references users (id)
);

-- Module 7 contract: payment obligations belong to an order. Deferred so the order and its obligation can be written
-- in either order inside the confirmation transaction.
alter table payment_obligations add constraint fk_payment_obligations_order_id foreign key (order_id)
    references orders (id) deferrable initially deferred;
