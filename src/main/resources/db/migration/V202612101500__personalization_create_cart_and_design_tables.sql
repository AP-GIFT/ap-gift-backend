-- Module 3 (cart, gift personalization and design approval). Carts never reserve stock and never create orders.
-- Products, variants and categories stay in the catalog (Module 2); these tables only refer to catalog ids.

create table carts (
    id                bigint generated always as identity,
    public_id         uuid          not null,
    guest_token_hash  varchar(64),
    customer_user_id  bigint,
    status            varchar(10)   not null,
    merged_into_id    bigint,
    revision          bigint        not null default 0,
    last_activity_at  timestamptz   not null,
    created_at        timestamptz   not null,
    updated_at        timestamptz   not null,
    constraint pk_carts primary key (id),
    constraint uq_carts_public_id unique (public_id),
    constraint uq_carts_guest_token_hash unique (guest_token_hash),
    constraint fk_carts_customer_user_id foreign key (customer_user_id) references users (id),
    constraint fk_carts_merged_into_id foreign key (merged_into_id) references carts (id),
    constraint ck_carts_status check (status in ('ACTIVE', 'MERGED')),
    -- an active cart belongs to exactly one guest token or one customer
    constraint ck_carts_holder check (status = 'MERGED'
        or ((guest_token_hash is not null) <> (customer_user_id is not null)))
);
create unique index uq_carts_active_customer on carts (customer_user_id)
    where status = 'ACTIVE' and customer_user_id is not null;

-- Files uploaded into a cart (reference images). The bytes and metadata are in stored_files (Module 1).
create table cart_files (
    id              bigint generated always as identity,
    cart_id         bigint        not null,
    stored_file_id  bigint        not null,
    created_at      timestamptz   not null,
    constraint pk_cart_files primary key (id),
    constraint uq_cart_files_stored_file_id unique (stored_file_id),
    constraint fk_cart_files_cart_id foreign key (cart_id) references carts (id),
    constraint fk_cart_files_stored_file_id foreign key (stored_file_id) references stored_files (id)
);
create index ix_cart_files_cart_id on cart_files (cart_id);

-- Top-level items have cart_id; gift box components have parent_item_id instead.
create table cart_items (
    id                   bigint generated always as identity,
    cart_id              bigint,
    parent_item_id       bigint,
    item_type            varchar(20)   not null,
    state                varchar(10)   not null,
    variant_id           bigint,
    quantity             integer       not null,
    added_unit_price     numeric(12,2),
    -- gift box personalization
    box_occasion         varchar(40),
    box_relationship     varchar(40),
    box_recipient_name   varchar(80),
    box_style            varchar(40),
    box_colour           varchar(40),
    box_wrapping         varchar(40),
    gift_message         varchar(250),
    instructions         varchar(1000),
    -- special sourcing request
    request_item_name    varchar(120),
    request_category_id  bigint,
    request_preferences  varchar(200),
    request_description  varchar(1000),
    request_budget       numeric(12,2),
    reference_file_id    bigint,
    created_at           timestamptz   not null,
    updated_at           timestamptz   not null,
    constraint pk_cart_items primary key (id),
    constraint fk_cart_items_cart_id foreign key (cart_id) references carts (id),
    constraint fk_cart_items_parent_item_id foreign key (parent_item_id) references cart_items (id),
    constraint fk_cart_items_variant_id foreign key (variant_id) references product_variants (id),
    constraint fk_cart_items_request_category_id foreign key (request_category_id) references categories (id),
    constraint fk_cart_items_reference_file_id foreign key (reference_file_id) references stored_files (id),
    constraint ck_cart_items_type check (item_type in ('PRODUCT', 'GIFT_BOX', 'SPECIAL_REQUEST')),
    constraint ck_cart_items_state check (state in ('DRAFT', 'ACTIVE')),
    constraint ck_cart_items_place check ((cart_id is null) <> (parent_item_id is null)),
    constraint ck_cart_items_box_top_level check (item_type <> 'GIFT_BOX' or cart_id is not null),
    constraint ck_cart_items_variant check ((item_type = 'PRODUCT') = (variant_id is not null)),
    constraint ck_cart_items_request check (item_type <> 'SPECIAL_REQUEST'
        or (request_item_name is not null and request_description is not null)),
    constraint ck_cart_items_quantity check (quantity between 1 and 10000),
    constraint ck_cart_items_price check (added_unit_price is null or added_unit_price >= 0),
    constraint ck_cart_items_budget check (request_budget is null or request_budget > 0)
);
create index ix_cart_items_cart_id on cart_items (cart_id);
create index ix_cart_items_parent_item_id on cart_items (parent_item_id);

-- Product-specific personalization values (keys defined by the catalog's customization fields).
create table cart_item_customizations (
    id            bigint generated always as identity,
    cart_item_id  bigint         not null,
    field_key     varchar(40)    not null,
    field_label   varchar(80)    not null,
    field_type    varchar(20)    not null,
    text_value    varchar(2000),
    file_id       bigint,
    constraint pk_cart_item_customizations primary key (id),
    constraint uq_cart_item_customizations_key unique (cart_item_id, field_key),
    constraint fk_cart_item_customizations_item foreign key (cart_item_id) references cart_items (id) on delete cascade,
    constraint fk_cart_item_customizations_file foreign key (file_id) references stored_files (id),
    constraint ck_cart_item_customizations_value check (text_value is not null or file_id is not null)
);

create sequence bulk_inquiry_reference_seq start with 1 increment by 1;

create table bulk_inquiries (
    id                  bigint generated always as identity,
    public_id           uuid          not null,
    reference           varchar(20),
    cart_id             bigint        not null,
    customer_user_id    bigint,
    status              varchar(10)   not null,
    organization_name   varchar(120),
    contact_email       varchar(254),
    contact_phone       varchar(20),
    category_id         bigint,
    requested_products  varchar(1000),
    quantity            integer,
    preferred_date      date,
    delivery_area       varchar(120),
    budget              numeric(12,2),
    requirements        varchar(1000),
    reference_file_id   bigint,
    submitted_at        timestamptz,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    constraint pk_bulk_inquiries primary key (id),
    constraint uq_bulk_inquiries_public_id unique (public_id),
    constraint uq_bulk_inquiries_reference unique (reference),
    constraint fk_bulk_inquiries_cart_id foreign key (cart_id) references carts (id),
    constraint fk_bulk_inquiries_customer_user_id foreign key (customer_user_id) references users (id),
    constraint fk_bulk_inquiries_category_id foreign key (category_id) references categories (id),
    constraint fk_bulk_inquiries_reference_file_id foreign key (reference_file_id) references stored_files (id),
    constraint ck_bulk_inquiries_status check (status in ('DRAFT', 'SUBMITTED')),
    constraint ck_bulk_inquiries_submitted check (status = 'DRAFT'
        or (customer_user_id is not null and reference is not null and submitted_at is not null)),
    constraint ck_bulk_inquiries_quantity check (quantity is null or quantity between 1 and 100000),
    constraint ck_bulk_inquiries_budget check (budget is null or budget > 0)
);
create index ix_bulk_inquiries_cart_id on bulk_inquiries (cart_id);
create index ix_bulk_inquiries_customer on bulk_inquiries (customer_user_id, status);

-- Design approval (mug artwork). Linked to an order item by reference; Module 4 owns the orders themselves.
create table design_requests (
    id                     bigint generated always as identity,
    public_id              uuid          not null,
    subject_type           varchar(20)   not null,
    subject_reference      varchar(80)   not null,
    customer_user_id       bigint        not null,
    product_name           varchar(160)  not null,
    customer_instructions  varchar(2000),
    status                 varchar(20)   not null,
    current_version        integer       not null default 0,
    approved_version       integer,
    approved_at            timestamptz,
    created_at             timestamptz   not null,
    updated_at             timestamptz   not null,
    version                bigint        not null default 0,
    constraint pk_design_requests primary key (id),
    constraint uq_design_requests_public_id unique (public_id),
    constraint uq_design_requests_subject unique (subject_type, subject_reference),
    constraint fk_design_requests_customer foreign key (customer_user_id) references users (id),
    constraint ck_design_requests_subject_type check (subject_type in ('ORDER_ITEM')),
    constraint ck_design_requests_status check (status in
        ('AWAITING_DESIGN', 'AWAITING_CUSTOMER', 'CHANGES_REQUESTED', 'APPROVED', 'CANCELLED')),
    constraint ck_design_requests_approved check ((status = 'APPROVED') = (approved_version is not null))
);
create index ix_design_requests_customer on design_requests (customer_user_id);
create index ix_design_requests_status on design_requests (status);

create table design_versions (
    id                 bigint generated always as identity,
    design_request_id  bigint         not null,
    version_number     integer        not null,
    file_id            bigint         not null,
    owner_note         varchar(1000),
    status             varchar(20)    not null,
    uploaded_by        bigint         not null,
    created_at         timestamptz    not null,
    decided_at         timestamptz,
    decided_by         bigint,
    constraint pk_design_versions primary key (id),
    constraint uq_design_versions_number unique (design_request_id, version_number),
    constraint fk_design_versions_request foreign key (design_request_id) references design_requests (id),
    constraint fk_design_versions_file foreign key (file_id) references stored_files (id),
    constraint fk_design_versions_uploaded_by foreign key (uploaded_by) references users (id),
    constraint fk_design_versions_decided_by foreign key (decided_by) references users (id),
    constraint ck_design_versions_number check (version_number >= 1),
    constraint ck_design_versions_status check (status in
        ('AWAITING_CUSTOMER', 'CHANGES_REQUESTED', 'APPROVED', 'SUPERSEDED'))
);

create table design_feedback (
    id                 bigint generated always as identity,
    design_version_id  bigint         not null,
    author_user_id     bigint         not null,
    author_role        varchar(10)    not null,
    kind               varchar(20)    not null,
    message            varchar(2000),
    created_at         timestamptz    not null,
    constraint pk_design_feedback primary key (id),
    constraint fk_design_feedback_version foreign key (design_version_id) references design_versions (id),
    constraint fk_design_feedback_author foreign key (author_user_id) references users (id),
    constraint ck_design_feedback_role check (author_role in ('OWNER', 'CUSTOMER')),
    constraint ck_design_feedback_kind check (kind in ('OWNER_NOTE', 'CHANGE_REQUEST', 'APPROVAL'))
);
create index ix_design_feedback_version on design_feedback (design_version_id);
