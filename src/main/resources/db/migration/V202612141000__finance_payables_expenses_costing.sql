-- Module 7 Part B: courier remittance and refund details on the customer payment ledger, supplier and service provider
-- payments, expense categories, expenses with correction history. Money is numeric(12,2) in LKR.
-- Order costing and profit are calculated on read from Modules 4, 5, 6 and 8; nothing derived is stored.

-- Customer ledger: how the money arrived (directly or remitted by a courier that collected COD) and refund reasons.
alter table payment_transactions
    add column channel      varchar(30)   not null default 'DIRECT',
    add column courier_name varchar(100),
    add column courier_fee  numeric(12,2);
alter table payment_transactions
    add constraint ck_payment_transactions_channel check (channel in ('DIRECT', 'COURIER_REMITTANCE')),
    add constraint ck_payment_transactions_remittance check (channel = 'DIRECT' and courier_name is null
        and courier_fee is null or channel = 'COURIER_REMITTANCE' and kind = 'PAYMENT' and payment_method = 'COD'
        and courier_name is not null),
    add constraint ck_payment_transactions_courier_fee check (courier_fee is null or courier_fee >= 0),
    add constraint ck_payment_transactions_refund_reason check (kind <> 'REFUND' or notes is not null);

-- Money paid by the shop to suppliers (against Module 6 purchases) and service providers (against Module 5 jobs).
-- Rows are never deleted; a mistaken payment is voided with a reason and stays in the history.
create table payable_payments (
    id                 bigint generated always as identity,
    payee_type         varchar(20)    not null,
    purchase_id        bigint,
    job_id             bigint,
    payee_id           bigint         not null,
    payee_name         varchar(150)   not null,
    source_reference   varchar(40)    not null,
    amount             numeric(12,2)  not null,
    paid_on            date           not null,
    payment_method     varchar(20)    not null,
    reference          varchar(100),
    notes              varchar(500),
    idempotency_key    varchar(100)   not null,
    status             varchar(20)    not null default 'ACTIVE',
    void_reason        varchar(300),
    voided_at          timestamptz,
    voided_by          bigint,
    recorded_by        bigint         not null,
    created_at         timestamptz    not null,
    updated_at         timestamptz    not null,
    created_by         varchar(100)   not null,
    updated_by         varchar(100)   not null,
    version            bigint         not null default 0,
    constraint pk_payable_payments primary key (id),
    constraint uq_payable_payments_idempotency unique (idempotency_key),
    constraint fk_payable_payments_purchase foreign key (purchase_id) references purchases (id),
    constraint fk_payable_payments_job foreign key (job_id) references outsourced_jobs (id),
    constraint fk_payable_payments_recorded_by foreign key (recorded_by) references users (id),
    constraint fk_payable_payments_voided_by foreign key (voided_by) references users (id),
    constraint ck_payable_payments_type check (payee_type = 'SUPPLIER' and purchase_id is not null and job_id is null
        or payee_type = 'SERVICE_PROVIDER' and job_id is not null and purchase_id is null),
    constraint ck_payable_payments_amount check (amount > 0),
    constraint ck_payable_payments_method check (payment_method in ('CASH', 'BANK_TRANSFER', 'CHEQUE', 'CARD', 'OTHER')),
    constraint ck_payable_payments_status check (status in ('ACTIVE', 'VOIDED')),
    constraint ck_payable_payments_void check ((status = 'VOIDED') = (voided_at is not null and void_reason is not null))
);
create index ix_payable_payments_purchase on payable_payments (purchase_id);
create index ix_payable_payments_job on payable_payments (job_id);
create index ix_payable_payments_paid_on on payable_payments (paid_on);

create table expense_categories (
    id             bigint generated always as identity,
    name           varchar(60)   not null,
    description    varchar(200),
    active         boolean       not null default true,
    display_order  integer       not null default 0,
    created_at     timestamptz   not null,
    updated_at     timestamptz   not null,
    created_by     varchar(100)  not null,
    updated_by     varchar(100)  not null,
    version        bigint        not null default 0,
    constraint pk_expense_categories primary key (id)
);
create unique index uq_expense_categories_name on expense_categories (lower(name));

-- Working categories for a small gift shop. The owner can rename, hide or add categories.
insert into expense_categories (name, description, display_order, created_at, updated_at, created_by, updated_by)
values ('Packaging materials', 'Boxes, wrapping, ribbons, cards and bags', 10, now(), now(), 'system', 'system'),
       ('Rent', 'Shop or storage rent', 20, now(), now(), 'system', 'system'),
       ('Utilities', 'Electricity, water, phone and internet', 30, now(), now(), 'system', 'system'),
       ('Transport', 'Fuel, taxis and transport not charged to a courier', 40, now(), now(), 'system', 'system'),
       ('Marketing', 'Advertising, social media boosts and printing', 50, now(), now(), 'system', 'system'),
       ('Equipment and tools', 'Shop equipment, printers and tools', 60, now(), now(), 'system', 'system'),
       ('Bank and service charges', 'Bank fees and payment charges', 70, now(), now(), 'system', 'system'),
       ('Staff and helpers', 'Wages and helper payments', 80, now(), now(), 'system', 'system'),
       ('Other', 'Anything that fits no other category', 90, now(), now(), 'system', 'system');

create sequence expense_reference_seq start with 1 increment by 1;

create table expenses (
    id                  bigint generated always as identity,
    reference           varchar(20)    not null,
    expense_date        date           not null,
    category_id         bigint         not null,
    payee               varchar(150)   not null,
    amount              numeric(12,2)  not null,
    payment_method      varchar(20)    not null,
    order_id            bigint,
    order_reference     varchar(40),
    external_reference  varchar(100),
    notes               varchar(1000),
    receipt_file_id     bigint,
    status              varchar(20)    not null default 'ACTIVE',
    void_reason         varchar(300),
    voided_at           timestamptz,
    idempotency_key     varchar(100)   not null,
    created_at          timestamptz    not null,
    updated_at          timestamptz    not null,
    created_by          varchar(100)   not null,
    updated_by          varchar(100)   not null,
    version             bigint         not null default 0,
    constraint pk_expenses primary key (id),
    constraint uq_expenses_reference unique (reference),
    constraint uq_expenses_idempotency unique (idempotency_key),
    constraint fk_expenses_category foreign key (category_id) references expense_categories (id),
    constraint fk_expenses_order foreign key (order_id) references orders (id),
    constraint fk_expenses_receipt foreign key (receipt_file_id) references stored_files (id),
    constraint ck_expenses_amount check (amount > 0),
    constraint ck_expenses_method check (payment_method in ('CASH', 'BANK_TRANSFER', 'CHEQUE', 'CARD', 'OTHER')),
    constraint ck_expenses_order check ((order_id is null) = (order_reference is null)),
    constraint ck_expenses_status check (status in ('ACTIVE', 'VOIDED')),
    constraint ck_expenses_void check ((status = 'VOIDED') = (voided_at is not null and void_reason is not null))
);
create index ix_expenses_date on expenses (expense_date);
create index ix_expenses_category on expenses (category_id);
create index ix_expenses_order on expenses (order_id);

-- Correction history: one append-only row per create, edit, receipt change and void with the full snapshot.
create table expense_history (
    id          bigint generated always as identity,
    expense_id  bigint         not null,
    action      varchar(30)    not null,
    snapshot    text           not null,
    reason      varchar(300),
    actor_id    bigint,
    created_at  timestamptz    not null,
    constraint pk_expense_history primary key (id),
    constraint fk_expense_history_expense foreign key (expense_id) references expenses (id),
    constraint ck_expense_history_action check (action in ('CREATED', 'UPDATED', 'RECEIPT_ATTACHED', 'VOIDED'))
);
create index ix_expense_history_expense on expense_history (expense_id);
