-- Module 5 (quotations): versioned custom quotations, customer decisions, service providers and outsourced jobs.
-- Owned exclusively by com.apgift.quotations. Other modules read this data only through com.apgift.quotations.api.
-- order_id refers to Module 4 orders (read-only reference; order status is changed only through Module 4).

create sequence job_reference_seq start with 1 increment by 1;

create table quotations (
    id                       bigint generated always as identity,
    reference                varchar(60)    not null,
    order_id                 bigint         not null,
    order_reference          varchar(40)    not null,
    customer_id              bigint         not null,
    version_number           integer        not null,
    status                   varchar(30)    not null,
    items_subtotal           numeric(12,2)  not null default 0,
    charges_total            numeric(12,2)  not null default 0,
    total                    numeric(12,2)  not null default 0,
    currency                 varchar(3)     not null default 'LKR',
    proposed_delivery_date   date,
    extra_preparation_days   integer        not null default 0,
    valid_until              date,
    owner_message            varchar(1000),
    based_on_version         integer,
    sent_at                  timestamptz,
    sent_by                  bigint,
    decided_at               timestamptz,
    created_at               timestamptz    not null,
    updated_at               timestamptz    not null,
    created_by               varchar(100)   not null,
    updated_by               varchar(100)   not null,
    version                  bigint         not null default 0,
    constraint pk_quotations primary key (id),
    constraint uq_quotations_reference unique (reference),
    constraint uq_quotations_order_version unique (order_id, version_number),
    constraint fk_quotations_order foreign key (order_id) references orders (id),
    constraint fk_quotations_customer foreign key (customer_id) references users (id),
    constraint ck_quotations_status check (status in ('DRAFT', 'SENT', 'ACCEPTED', 'DECLINED',
        'CHANGES_REQUESTED', 'SUPERSEDED', 'WITHDRAWN')),
    constraint ck_quotations_version_number check (version_number > 0),
    constraint ck_quotations_amounts check (items_subtotal >= 0 and charges_total >= 0 and total >= 0),
    constraint ck_quotations_currency check (currency = 'LKR'),
    constraint ck_quotations_extra_days check (extra_preparation_days between 0 and 60),
    constraint ck_quotations_sent check (status = 'DRAFT' or (sent_at is not null and valid_until is not null
        and proposed_delivery_date is not null and total > 0))
);

-- at most one draft and at most one sent (awaiting decision) version per order
create unique index uq_quotations_one_draft on quotations (order_id) where status = 'DRAFT';
create unique index uq_quotations_one_sent on quotations (order_id) where status = 'SENT';
create index ix_quotations_status on quotations (status);

create table quotation_items (
    id                       bigint generated always as identity,
    quotation_id             bigint         not null,
    line_number              integer        not null,
    source_item_reference    varchar(80),
    product_id               bigint,
    variant_id               bigint,
    title                    varchar(200)   not null,
    requested_quantity       integer,
    quantity                 integer        not null,
    unit_price               numeric(12,2)  not null,
    line_total               numeric(12,2)  not null,
    substitution             boolean        not null default false,
    note                     varchar(500),
    constraint pk_quotation_items primary key (id),
    constraint fk_quotation_items_quotation foreign key (quotation_id) references quotations (id),
    constraint uq_quotation_items_line unique (quotation_id, line_number),
    constraint ck_quotation_items_quantity check (quantity > 0 and quantity <= 999),
    constraint ck_quotation_items_amounts check (unit_price >= 0 and line_total = unit_price * quantity)
);

create table quotation_charges (
    id                       bigint generated always as identity,
    quotation_id             bigint         not null,
    position                 integer        not null,
    charge_type              varchar(30)    not null,
    label                    varchar(120)   not null,
    amount                   numeric(12,2)  not null,
    constraint pk_quotation_charges primary key (id),
    constraint fk_quotation_charges_quotation foreign key (quotation_id) references quotations (id),
    constraint ck_quotation_charges_type check (charge_type in ('PACKAGING', 'CUSTOMIZATION', 'OUTSOURCING',
        'DELIVERY', 'OTHER')),
    constraint ck_quotation_charges_amount check (amount >= 0)
);

create unique index uq_quotation_charges_one_delivery on quotation_charges (quotation_id)
    where charge_type = 'DELIVERY';

-- one customer decision per quotation version: duplicate or repeated decisions are refused by the database too
create table quotation_decisions (
    id                       bigint generated always as identity,
    quotation_id             bigint         not null,
    decision                 varchar(30)    not null,
    customer_id              bigint         not null,
    message                  varchar(1000),
    decided_at               timestamptz    not null,
    constraint pk_quotation_decisions primary key (id),
    constraint uq_quotation_decisions_quotation unique (quotation_id),
    constraint fk_quotation_decisions_quotation foreign key (quotation_id) references quotations (id),
    constraint fk_quotation_decisions_customer foreign key (customer_id) references users (id),
    constraint ck_quotation_decisions_decision check (decision in ('ACCEPTED', 'DECLINED', 'CHANGES_REQUESTED'))
);

-- Sent versions are immutable: items and charges may change only while their quotation is a draft.
create function quotations_guard_lines() returns trigger as $$
declare
    q_status varchar(30);
begin
    select status into q_status from quotations
        where id = coalesce(new.quotation_id, old.quotation_id);
    if q_status is distinct from 'DRAFT' then
        raise exception 'quotation % is not a draft; its lines are immutable', coalesce(new.quotation_id, old.quotation_id);
    end if;
    return coalesce(new, old);
end;
$$ language plpgsql;

create trigger trg_quotation_items_immutable before insert or update or delete on quotation_items
    for each row execute function quotations_guard_lines();
create trigger trg_quotation_charges_immutable before insert or update or delete on quotation_charges
    for each row execute function quotations_guard_lines();

-- Prices, dates and terms of a sent version never change (status and decision timestamps may).
create function quotations_guard_terms() returns trigger as $$
begin
    if old.status <> 'DRAFT' and (new.items_subtotal <> old.items_subtotal or new.charges_total <> old.charges_total
            or new.total <> old.total or new.proposed_delivery_date is distinct from old.proposed_delivery_date
            or new.valid_until is distinct from old.valid_until
            or new.extra_preparation_days <> old.extra_preparation_days
            or new.owner_message is distinct from old.owner_message
            or new.version_number <> old.version_number or new.order_id <> old.order_id) then
        raise exception 'quotation % was sent; its terms are immutable', old.id;
    end if;
    if old.status <> 'DRAFT' and new.status = 'DRAFT' then
        raise exception 'quotation % cannot return to draft', old.id;
    end if;
    return new;
end;
$$ language plpgsql;

create trigger trg_quotations_terms_immutable before update on quotations
    for each row execute function quotations_guard_terms();

create table service_providers (
    id                       bigint generated always as identity,
    name                     varchar(120)   not null,
    service_type             varchar(40)    not null,
    contact_person           varchar(120),
    phone                    varchar(30),
    email                    varchar(254),
    address                  varchar(300),
    default_lead_days        integer        not null default 0,
    notes                    varchar(1000),
    active                   boolean        not null default true,
    created_at               timestamptz    not null,
    updated_at               timestamptz    not null,
    created_by               varchar(100)   not null,
    updated_by               varchar(100)   not null,
    version                  bigint         not null default 0,
    constraint pk_service_providers primary key (id),
    constraint ck_service_providers_type check (service_type in ('MUG_PRINTING', 'CAKE_PREPARATION',
        'FLOWER_PREPARATION', 'OTHER')),
    constraint ck_service_providers_lead check (default_lead_days between 0 and 60)
);

create unique index uq_service_providers_name on service_providers (lower(name));

create table outsourced_jobs (
    id                       bigint generated always as identity,
    reference                varchar(30)    not null,
    order_id                 bigint         not null,
    order_reference          varchar(40)    not null,
    order_item_reference     varchar(80),
    job_type                 varchar(40)    not null,
    title                    varchar(200)   not null,
    description              varchar(1000),
    provider_id              bigint,
    quantity                 integer        not null default 1,
    due_date                 date           not null,
    status                   varchar(30)    not null,
    design_approval_required boolean        not null default false,
    printing_design_version  integer,
    estimated_cost           numeric(12,2),
    actual_cost              numeric(12,2),
    actual_cost_recorded_at  timestamptz,
    actual_cost_recorded_by  bigint,
    started_at               timestamptz,
    completed_at             timestamptz,
    cancelled_at             timestamptz,
    created_at               timestamptz    not null,
    updated_at               timestamptz    not null,
    created_by               varchar(100)   not null,
    updated_by               varchar(100)   not null,
    version                  bigint         not null default 0,
    constraint pk_outsourced_jobs primary key (id),
    constraint uq_outsourced_jobs_reference unique (reference),
    constraint fk_outsourced_jobs_order foreign key (order_id) references orders (id),
    constraint fk_outsourced_jobs_provider foreign key (provider_id) references service_providers (id),
    constraint ck_outsourced_jobs_type check (job_type in ('MUG_DESIGN', 'MUG_PRINTING', 'CAKE_PREPARATION',
        'FLOWER_PREPARATION', 'OTHER_CUSTOMIZATION')),
    constraint ck_outsourced_jobs_status check (status in ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    constraint ck_outsourced_jobs_quantity check (quantity > 0 and quantity <= 999),
    constraint ck_outsourced_jobs_costs check ((estimated_cost is null or estimated_cost >= 0)
        and (actual_cost is null or actual_cost >= 0)),
    constraint ck_outsourced_jobs_actual_recorded check ((actual_cost is null) = (actual_cost_recorded_at is null)),
    constraint ck_outsourced_jobs_printing check (job_type <> 'MUG_PRINTING'
        or status in ('PENDING', 'CANCELLED') or printing_design_version is not null)
);

create index ix_outsourced_jobs_order on outsourced_jobs (order_id);
create index ix_outsourced_jobs_status_due on outsourced_jobs (status, due_date);

-- An actual cost is recorded once and never changed (Module 7 costing relies on it).
create function outsourced_jobs_guard_cost() returns trigger as $$
begin
    if old.actual_cost is not null and (new.actual_cost is distinct from old.actual_cost) then
        raise exception 'job % actual cost was already recorded', old.id;
    end if;
    return new;
end;
$$ language plpgsql;

create trigger trg_outsourced_jobs_cost_once before update on outsourced_jobs
    for each row execute function outsourced_jobs_guard_cost();

create table job_status_history (
    id                       bigint generated always as identity,
    job_id                   bigint         not null,
    from_status              varchar(30),
    to_status                varchar(30)    not null,
    note                     varchar(500),
    actor_id                 bigint,
    created_at               timestamptz    not null,
    constraint pk_job_status_history primary key (id),
    constraint fk_job_status_history_job foreign key (job_id) references outsourced_jobs (id)
);

create index ix_job_status_history_job on job_status_history (job_id, created_at);
