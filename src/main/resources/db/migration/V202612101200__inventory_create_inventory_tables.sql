-- Module 6 (inventory, purchases and suppliers). Stock quantities are owned exclusively by this module.
-- Products and variants stay in the catalog (Module 2); these tables only refer to catalog ids.

create table inventory_balances (
    id                  bigint generated always as identity,
    variant_id          bigint        not null,
    product_id          bigint        not null,
    on_hand_quantity    integer       not null default 0,
    reserved_quantity   integer       not null default 0,
    low_stock_threshold integer       not null default 3,
    tracked             boolean       not null default true,
    average_unit_cost   numeric(12,2),
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    updated_by          varchar(100)  not null,
    version             bigint        not null default 0,
    constraint pk_inventory_balances primary key (id),
    constraint uq_inventory_balances_variant_id unique (variant_id),
    constraint fk_inventory_balances_variant_id foreign key (variant_id) references product_variants (id),
    constraint ck_inventory_balances_on_hand check (on_hand_quantity >= 0),
    constraint ck_inventory_balances_reserved check (reserved_quantity >= 0 and reserved_quantity <= on_hand_quantity),
    constraint ck_inventory_balances_threshold check (low_stock_threshold >= 0 and low_stock_threshold <= 100000),
    constraint ck_inventory_balances_cost check (average_unit_cost is null or average_unit_cost >= 0)
);
create index ix_inventory_balances_product_id on inventory_balances (product_id);

create table inventory_reservations (
    id              bigint generated always as identity,
    variant_id      bigint        not null,
    product_id      bigint        not null,
    quantity        integer       not null,
    status          varchar(20)   not null,
    reference_type  varchar(30)   not null,
    reference_id    varchar(60)   not null,
    reserved_at     timestamptz   not null,
    released_at     timestamptz,
    issued_at       timestamptz,
    release_reason  varchar(200),
    issued_unit_cost numeric(12,2),
    created_by      varchar(100)  not null,
    constraint pk_inventory_reservations primary key (id),
    constraint fk_inventory_reservations_variant_id foreign key (variant_id) references product_variants (id),
    constraint uq_inventory_reservations_reference unique (reference_type, reference_id, variant_id),
    constraint ck_inventory_reservations_quantity check (quantity > 0),
    constraint ck_inventory_reservations_status check (status in ('ACTIVE', 'RELEASED', 'ISSUED'))
);
create index ix_inventory_reservations_variant_status on inventory_reservations (variant_id, status);

create table stock_movements (
    id                  bigint generated always as identity,
    variant_id          bigint        not null,
    product_id          bigint        not null,
    movement_type       varchar(30)   not null,
    on_hand_change      integer       not null,
    reserved_change     integer       not null,
    on_hand_after       integer       not null,
    reserved_after      integer       not null,
    reason              varchar(30),
    note                varchar(500),
    reference_type      varchar(30),
    reference_id        varchar(60),
    unit_cost           numeric(12,2),
    average_cost_after  numeric(12,2),
    created_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    constraint pk_stock_movements primary key (id),
    constraint fk_stock_movements_variant_id foreign key (variant_id) references product_variants (id),
    constraint ck_stock_movements_type check (movement_type in
        ('RECEIPT', 'ADJUSTMENT_IN', 'ADJUSTMENT_OUT', 'RESERVATION', 'RELEASE', 'ISSUE')),
    constraint ck_stock_movements_after check (on_hand_after >= 0 and reserved_after >= 0)
);
create index ix_stock_movements_variant_created on stock_movements (variant_id, created_at desc, id desc);
create index ix_stock_movements_reference on stock_movements (reference_type, reference_id);

create table suppliers (
    id              bigint generated always as identity,
    name            varchar(120)  not null,
    contact_person  varchar(120),
    phone           varchar(30),
    email           varchar(254),
    address         varchar(300),
    supplier_type   varchar(60),
    notes           varchar(1000),
    active          boolean       not null default true,
    created_at      timestamptz   not null,
    updated_at      timestamptz   not null,
    created_by      varchar(100)  not null,
    updated_by      varchar(100)  not null,
    version         bigint        not null default 0,
    constraint pk_suppliers primary key (id)
);
create unique index uq_suppliers_name on suppliers (lower(name));

create table purchases (
    id                  bigint generated always as identity,
    reference           varchar(20)   not null,
    supplier_id         bigint        not null,
    purchase_date       date          not null,
    expected_date       date,
    supplier_invoice_no varchar(60),
    notes               varchar(1000),
    receiving_status    varchar(30)   not null,
    total_cost          numeric(12,2) not null,
    cancelled_at        timestamptz,
    cancel_reason       varchar(300),
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    updated_by          varchar(100)  not null,
    version             bigint        not null default 0,
    constraint pk_purchases primary key (id),
    constraint uq_purchases_reference unique (reference),
    constraint fk_purchases_supplier_id foreign key (supplier_id) references suppliers (id),
    constraint ck_purchases_status check (receiving_status in
        ('PENDING_RECEIPT', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED')),
    constraint ck_purchases_total check (total_cost >= 0)
);
create index ix_purchases_supplier_id on purchases (supplier_id);
create index ix_purchases_purchase_date on purchases (purchase_date desc);

create table purchase_items (
    id                  bigint generated always as identity,
    purchase_id         bigint        not null,
    variant_id          bigint        not null,
    product_id          bigint        not null,
    product_name        varchar(150)  not null,
    variant_label       varchar(100),
    sku                 varchar(60)   not null,
    ordered_quantity    integer       not null,
    unit_cost           numeric(12,2) not null,
    line_total          numeric(12,2) not null,
    accepted_quantity   integer       not null default 0,
    damaged_quantity    integer       not null default 0,
    missing_quantity    integer       not null default 0,
    line_no             integer       not null,
    constraint pk_purchase_items primary key (id),
    constraint fk_purchase_items_purchase_id foreign key (purchase_id) references purchases (id),
    constraint fk_purchase_items_variant_id foreign key (variant_id) references product_variants (id),
    constraint uq_purchase_items_variant unique (purchase_id, variant_id),
    constraint ck_purchase_items_quantity check (ordered_quantity > 0),
    constraint ck_purchase_items_cost check (unit_cost >= 0 and line_total >= 0),
    constraint ck_purchase_items_received check (accepted_quantity >= 0 and damaged_quantity >= 0
        and missing_quantity >= 0 and accepted_quantity + damaged_quantity + missing_quantity <= ordered_quantity)
);
create index ix_purchase_items_variant_id on purchase_items (variant_id);

create table stock_receipts (
    id              bigint generated always as identity,
    purchase_id     bigint        not null,
    receipt_key     varchar(80)   not null,
    received_date   date          not null,
    notes           varchar(500),
    created_at      timestamptz   not null,
    created_by      varchar(100)  not null,
    constraint pk_stock_receipts primary key (id),
    constraint fk_stock_receipts_purchase_id foreign key (purchase_id) references purchases (id),
    constraint uq_stock_receipts_receipt_key unique (purchase_id, receipt_key)
);

create table stock_receipt_items (
    id                  bigint generated always as identity,
    stock_receipt_id    bigint        not null,
    purchase_item_id    bigint        not null,
    variant_id          bigint        not null,
    accepted_quantity   integer       not null,
    damaged_quantity    integer       not null,
    missing_quantity    integer       not null,
    unit_cost           numeric(12,2) not null,
    constraint pk_stock_receipt_items primary key (id),
    constraint fk_stock_receipt_items_stock_receipt_id foreign key (stock_receipt_id) references stock_receipts (id),
    constraint fk_stock_receipt_items_purchase_item_id foreign key (purchase_item_id) references purchase_items (id),
    constraint ck_stock_receipt_items_quantity check (accepted_quantity >= 0 and damaged_quantity >= 0
        and missing_quantity >= 0 and accepted_quantity + damaged_quantity + missing_quantity > 0)
);
create index ix_stock_receipt_items_receipt on stock_receipt_items (stock_receipt_id);

create sequence purchase_reference_seq start with 1 increment by 1;
