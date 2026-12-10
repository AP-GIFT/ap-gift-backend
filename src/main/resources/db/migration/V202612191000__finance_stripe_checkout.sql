alter table orders drop constraint ck_orders_payment_method,
    add constraint ck_orders_payment_method check (payment_method in ('COD', 'BANK_TRANSFER', 'STRIPE'));
alter table payment_obligations drop constraint ck_payment_obligations_method,
    add constraint ck_payment_obligations_method check (payment_method in ('COD', 'BANK_TRANSFER', 'STRIPE'));
alter table payment_transactions drop constraint ck_payment_transactions_method,
    alter column recorded_by drop not null,
    add constraint ck_payment_transactions_method check (payment_method in ('COD', 'BANK_TRANSFER', 'STRIPE')),
    add constraint ck_payment_transactions_actor check (
        (recorded_by is null) = (payment_method = 'STRIPE' and kind = 'PAYMENT')
    );

create table stripe_checkout_attempts (
    id uuid primary key,
    obligation_id bigint not null references payment_obligations (id),
    amount_minor bigint not null check (amount_minor > 0),
    expires_at timestamptz not null,
    session_id varchar(100) unique,
    status varchar(12) not null check (status in ('ACTIVE', 'PAID', 'EXPIRED')),
    constraint ck_stripe_paid_session check (status <> 'PAID' or session_id is not null)
);
create unique index uq_stripe_active_attempt on stripe_checkout_attempts (obligation_id) where status = 'ACTIVE';
create unique index uq_stripe_paid_attempt on stripe_checkout_attempts (obligation_id) where status = 'PAID';
create unique index uq_stripe_refund_reference on payment_transactions (reference)
    where payment_method = 'STRIPE' and kind = 'REFUND';
