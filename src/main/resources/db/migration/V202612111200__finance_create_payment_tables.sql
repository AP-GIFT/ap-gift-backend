-- Module 7 Part A: payment settings, payment obligations, payment proofs and payment transactions.
-- Only Cash on Delivery and Bank Transfer exist. No bank details are seeded: Bank Transfer stays off until the owner
-- enters approved account details. Money is numeric(12,2) in LKR.
--
-- order_id / order_reference refer to Module 4 orders. Module 4 does not exist yet, so there is no foreign key;
-- Module 4 adds "fk_payment_obligations_order" in its own migration when the orders table is created.

create table payment_settings (
    id                     smallint      not null,
    cod_enabled            boolean       not null default true,
    bank_transfer_enabled  boolean       not null default false,
    bank_name              varchar(100),
    bank_branch            varchar(100),
    account_holder         varchar(120),
    account_number         varchar(40),
    transfer_instructions  varchar(1000),
    created_at             timestamptz   not null,
    updated_at             timestamptz   not null,
    created_by             varchar(100)  not null,
    updated_by             varchar(100)  not null,
    version                bigint        not null default 0,
    constraint pk_payment_settings primary key (id),
    constraint ck_payment_settings_single check (id = 1),
    constraint ck_payment_settings_one_method check (cod_enabled or bank_transfer_enabled),
    constraint ck_payment_settings_bank_details check (not bank_transfer_enabled or (bank_name is not null
        and bank_branch is not null and account_holder is not null and account_number is not null))
);

insert into payment_settings (id, created_at, updated_at, created_by, updated_by)
values (1, now(), now(), 'system', 'system');

create table payment_obligations (
    id                  bigint generated always as identity,
    order_id            bigint         not null,
    order_reference     varchar(40)    not null,
    customer_id         bigint         not null,
    order_type          varchar(20)    not null,
    payment_method      varchar(20)    not null,
    amount_due          numeric(12,2)  not null,
    currency            varchar(3)     not null default 'LKR',
    status              varchar(30)    not null,
    idempotency_key     varchar(100)   not null,
    cancelled_reason    varchar(300),
    created_at          timestamptz    not null,
    updated_at          timestamptz    not null,
    created_by          varchar(100)   not null,
    updated_by          varchar(100)   not null,
    version             bigint         not null default 0,
    constraint pk_payment_obligations primary key (id),
    constraint uq_payment_obligations_order unique (order_id),
    constraint uq_payment_obligations_reference unique (order_reference),
    constraint uq_payment_obligations_idempotency unique (idempotency_key),
    constraint fk_payment_obligations_customer foreign key (customer_id) references users (id),
    constraint ck_payment_obligations_amount check (amount_due > 0),
    constraint ck_payment_obligations_currency check (currency = 'LKR'),
    constraint ck_payment_obligations_order_type check (order_type in ('STANDARD', 'CUSTOM')),
    constraint ck_payment_obligations_method check (payment_method in ('COD', 'BANK_TRANSFER')),
    constraint ck_payment_obligations_status check (status in
        ('PENDING', 'AWAITING_VERIFICATION', 'PARTIALLY_PAID', 'PAID', 'CANCELLED'))
);
create index ix_payment_obligations_customer on payment_obligations (customer_id);
create index ix_payment_obligations_status on payment_obligations (status);

create table payment_proofs (
    id                     bigint generated always as identity,
    public_id              uuid           not null,
    obligation_id          bigint         not null,
    file_id                bigint         not null,
    submitted_by           bigint         not null,
    amount_reported        numeric(12,2)  not null,
    transaction_reference  varchar(100)   not null,
    paid_on                date           not null,
    status                 varchar(20)    not null,
    idempotency_key        varchar(100)   not null,
    review_note            varchar(300),
    reviewed_by            bigint,
    reviewed_at            timestamptz,
    created_at             timestamptz    not null,
    updated_at             timestamptz    not null,
    created_by             varchar(100)   not null,
    updated_by             varchar(100)   not null,
    version                bigint         not null default 0,
    constraint pk_payment_proofs primary key (id),
    constraint uq_payment_proofs_public_id unique (public_id),
    constraint uq_payment_proofs_file unique (file_id),
    constraint uq_payment_proofs_idempotency unique (idempotency_key),
    constraint fk_payment_proofs_obligation foreign key (obligation_id) references payment_obligations (id),
    constraint fk_payment_proofs_file foreign key (file_id) references stored_files (id),
    constraint fk_payment_proofs_submitted_by foreign key (submitted_by) references users (id),
    constraint fk_payment_proofs_reviewed_by foreign key (reviewed_by) references users (id),
    constraint ck_payment_proofs_amount check (amount_reported > 0),
    constraint ck_payment_proofs_status check (status in ('SUBMITTED', 'VERIFIED', 'REJECTED')),
    constraint ck_payment_proofs_review check ((status = 'SUBMITTED') = (reviewed_at is null))
);
create index ix_payment_proofs_obligation on payment_proofs (obligation_id);
-- Same bank reference may not be submitted twice for one obligation (case-insensitive).
create unique index uq_payment_proofs_reference on payment_proofs (obligation_id, lower(transaction_reference))
    where status <> 'REJECTED';

-- Ledger of money actually received (and, from Part B, refunded). Rows are never updated or deleted.
create table payment_transactions (
    id                 bigint generated always as identity,
    obligation_id      bigint         not null,
    kind               varchar(20)    not null,
    payment_method     varchar(20)    not null,
    amount             numeric(12,2)  not null,
    received_on        date           not null,
    reference          varchar(100),
    proof_id           bigint,
    idempotency_key    varchar(100)   not null,
    recorded_by        bigint         not null,
    notes              varchar(300),
    created_at         timestamptz    not null,
    created_by         varchar(100)   not null,
    constraint pk_payment_transactions primary key (id),
    constraint uq_payment_transactions_idempotency unique (idempotency_key),
    constraint uq_payment_transactions_proof unique (proof_id),
    constraint fk_payment_transactions_obligation foreign key (obligation_id) references payment_obligations (id),
    constraint fk_payment_transactions_proof foreign key (proof_id) references payment_proofs (id),
    constraint fk_payment_transactions_recorded_by foreign key (recorded_by) references users (id),
    constraint ck_payment_transactions_amount check (amount > 0),
    constraint ck_payment_transactions_kind check (kind in ('PAYMENT', 'REFUND')),
    constraint ck_payment_transactions_method check (payment_method in ('COD', 'BANK_TRANSFER'))
);
create index ix_payment_transactions_obligation on payment_transactions (obligation_id);
