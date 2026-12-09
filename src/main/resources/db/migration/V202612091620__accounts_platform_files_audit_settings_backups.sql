-- Module 1 shared platform services: stored files, audit events, business settings,
-- store policies and backup records.

create table stored_files (
    id                 bigint generated always as identity,
    public_id          uuid          not null,
    uploaded_by        bigint,
    purpose            varchar(40)   not null,
    visibility         varchar(10)   not null,
    original_name      varchar(255)  not null,
    content_type       varchar(100)  not null,
    size_bytes         bigint        not null,
    sha256             varchar(64)   not null,
    storage_key        varchar(200)  not null,
    created_at         timestamptz   not null,
    deleted_at         timestamptz,
    constraint pk_stored_files primary key (id),
    constraint uq_stored_files_public_id unique (public_id),
    constraint uq_stored_files_storage_key unique (storage_key),
    constraint fk_stored_files_uploaded_by foreign key (uploaded_by) references users (id) on delete set null,
    constraint ck_stored_files_visibility check (visibility in ('PUBLIC', 'PRIVATE')),
    constraint ck_stored_files_size check (size_bytes > 0)
);

-- Append-only security and administration log. No foreign keys, so it survives deletions,
-- and it is excluded from database backups so a restore never rewrites history.
create table audit_events (
    id              bigint generated always as identity,
    occurred_at     timestamptz   not null,
    actor_user_id   bigint,
    actor_role      varchar(20),
    action          varchar(60)   not null,
    target_type     varchar(60),
    target_id       varchar(100),
    ip_address      varchar(45),
    details         text,
    constraint pk_audit_events primary key (id)
);
create index ix_audit_events_occurred_at on audit_events (occurred_at desc);
create index ix_audit_events_actor_user_id on audit_events (actor_user_id);

-- Exactly one row (id = 1): the public business profile shown on the Contact and Policies page.
create table business_settings (
    id                smallint      not null,
    business_name     varchar(120)  not null,
    description       varchar(500),
    shop_address      varchar(300)  not null,
    contact_phone     varchar(16),
    whatsapp_number   varchar(16),
    email             varchar(254),
    facebook_url      varchar(300),
    instagram_url     varchar(300),
    opening_hours     varchar(300),
    logo_file_id      bigint,
    created_at        timestamptz   not null,
    updated_at        timestamptz   not null,
    created_by        varchar(100)  not null,
    updated_by        varchar(100)  not null,
    version           bigint        not null default 0,
    constraint pk_business_settings primary key (id),
    constraint ck_business_settings_single_row check (id = 1),
    constraint fk_business_settings_logo_file_id foreign key (logo_file_id) references stored_files (id)
);

create table store_policies (
    id             bigint generated always as identity,
    slug           varchar(60)   not null,
    category       varchar(10)   not null,
    title          varchar(150)  not null,
    content        text          not null,
    display_order  integer       not null default 0,
    published      boolean       not null default false,
    created_at     timestamptz   not null,
    updated_at     timestamptz   not null,
    created_by     varchar(100)  not null,
    updated_by     varchar(100)  not null,
    version        bigint        not null default 0,
    constraint pk_store_policies primary key (id),
    constraint uq_store_policies_slug unique (slug),
    constraint ck_store_policies_category check (category in ('POLICY', 'FAQ')),
    constraint ck_store_policies_slug check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
);

-- Backup catalogue. Excluded from the backup files themselves so a restore never removes
-- knowledge of newer backups.
create table backup_records (
    id                  bigint generated always as identity,
    reference           varchar(30)   not null,
    status              varchar(20)   not null,
    trigger_type        varchar(20)   not null,
    file_name           varchar(100),
    size_bytes          bigint,
    sha256              varchar(64),
    schema_version      varchar(50),
    started_at          timestamptz   not null,
    completed_at        timestamptz,
    failure_reason      varchar(300),
    created_by          bigint,
    last_restored_at    timestamptz,
    constraint pk_backup_records primary key (id),
    constraint uq_backup_records_reference unique (reference),
    constraint ck_backup_records_status check (status in ('RUNNING', 'CREATED', 'FAILED')),
    constraint ck_backup_records_trigger check (trigger_type in ('MANUAL', 'PRE_RESTORE'))
);

-- Starting content. Only facts already approved in the project documents are published;
-- contact numbers stay empty until the owner enters approved values.
insert into business_settings (id, business_name, description, shop_address, created_at, updated_at,
                               created_by, updated_by)
values (1, 'AP Gift and Teddy Bears', 'Thoughtful gifts and teddy bears, made personal in Sri Lanka.',
        'Public Market, Maho, Kurunegala District, Sri Lanka', now(), now(), 'system', 'system');

insert into store_policies (slug, category, title, content, display_order, published, created_at, updated_at,
                            created_by, updated_by)
values
    ('delivery-time', 'FAQ', 'How long does delivery take?',
     'Allow a minimum of three working days for preparation and scheduling. Sundays, public holidays and other configured non-working dates are excluded. Dates depend on availability; courier arrival times are not guaranteed.',
     10, true, now(), now(), 'system', 'system'),
    ('payment-methods', 'FAQ', 'How can I pay?',
     'Cash on Delivery or Bank Transfer. AP Gift manually verifies bank transfer receipts. Payment status is separate from order status.',
     20, true, now(), now(), 'system', 'system'),
    ('customization', 'FAQ', 'Can I customize a gift?',
     'Yes. The owner reviews customized items, gift boxes, bulk orders and sourcing requests. Confirm the final quoted price and delivery arrangements before the order can proceed. Customized cakes are available only in approved nearby areas.',
     30, true, now(), now(), 'system', 'system'),
    ('bulk-orders', 'FAQ', 'How do I place a bulk order?',
     'Send an inquiry so the owner can review availability, quantity, pricing and timing.',
     40, true, now(), now(), 'system', 'system'),
    ('privacy', 'POLICY', 'Privacy notice',
     'Order tracking requires the order reference and a verified registered phone number. The full privacy policy will be published once the owner approves it.',
     10, false, now(), now(), 'system', 'system'),
    ('cancellation-returns', 'POLICY', 'Cancellation and returns',
     'Draft: the owner-approved cancellation, return and refund policy has not been supplied yet.',
     20, false, now(), now(), 'system', 'system');
