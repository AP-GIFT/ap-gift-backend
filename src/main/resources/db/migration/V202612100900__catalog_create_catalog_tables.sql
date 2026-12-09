-- Module 2 (catalog): categories, products, variants, images and customization field definitions.
-- The catalog owns product information and selling prices only. Stock quantities belong to
-- Module 6 (inventory) and acquisition costs to Modules 6/7, so no such columns exist here.

create table categories (
    id              bigint generated always as identity,
    name            varchar(80)   not null,
    slug            varchar(90)   not null,
    description     varchar(300),
    display_order   integer       not null default 0,
    active          boolean       not null default true,
    image_file_id   bigint,
    image_public_id uuid,
    created_at      timestamptz   not null,
    updated_at      timestamptz   not null,
    created_by      varchar(100)  not null,
    updated_by      varchar(100)  not null,
    version         bigint        not null default 0,
    constraint pk_categories primary key (id),
    constraint uq_categories_slug unique (slug),
    constraint fk_categories_image_file_id foreign key (image_file_id) references stored_files (id) on delete set null
);
create unique index uq_categories_name_ci on categories (lower(name));

create table products (
    id                  bigint generated always as identity,
    category_id         bigint        not null,
    name                varchar(120)  not null,
    slug                varchar(140)  not null,
    short_description   varchar(300),
    description         varchar(4000),
    pricing_mode        varchar(20)   not null,
    fulfilment_type     varchar(20)   not null,
    preparation_days    integer       not null default 0,
    gift_box_eligible   boolean       not null default false,
    featured            boolean       not null default false,
    status              varchar(10)   not null,
    -- Denormalised from active variants for price filtering and sorting; null when the
    -- price is confirmed by quotation (never zero).
    price_from          numeric(12,2),
    price_to            numeric(12,2),
    archived_at         timestamptz,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    updated_by          varchar(100)  not null,
    version             bigint        not null default 0,
    constraint pk_products primary key (id),
    constraint uq_products_slug unique (slug),
    constraint fk_products_category_id foreign key (category_id) references categories (id),
    constraint ck_products_pricing_mode check (pricing_mode in ('FIXED_PRICE', 'QUOTATION_REQUIRED')),
    constraint ck_products_fulfilment_type check (fulfilment_type in ('STOCKED', 'MADE_TO_ORDER')),
    constraint ck_products_status check (status in ('ACTIVE', 'INACTIVE', 'ARCHIVED')),
    constraint ck_products_preparation_days check (preparation_days between 0 and 60),
    constraint ck_products_quotation_price check (pricing_mode = 'FIXED_PRICE' or (price_from is null and price_to is null)),
    constraint ck_products_gift_box check (not gift_box_eligible or pricing_mode = 'FIXED_PRICE')
);
create index ix_products_category_id on products (category_id);
create index ix_products_status on products (status);
create index ix_products_price_from on products (price_from);

create table product_occasions (
    product_id  bigint       not null,
    occasion    varchar(20)  not null,
    constraint pk_product_occasions primary key (product_id, occasion),
    constraint fk_product_occasions_product_id foreign key (product_id) references products (id) on delete cascade,
    constraint ck_product_occasions_occasion check (occasion in
        ('BIRTHDAY', 'VALENTINES', 'ANNIVERSARY', 'GRADUATION', 'WEDDING', 'CHRISTMAS', 'NEW_YEAR', 'MOTHERS_DAY',
         'FATHERS_DAY', 'OTHER'))
);

-- Every product has at least one variant; carts, orders and stock refer to variant ids.
-- Variants are deactivated, never deleted, so historical references stay valid.
create table product_variants (
    id              bigint generated always as identity,
    product_id      bigint        not null,
    sku             varchar(60)   not null,
    size_label      varchar(40),
    color_label     varchar(40),
    price           numeric(12,2),
    active          boolean       not null default true,
    display_order   integer       not null default 0,
    created_at      timestamptz   not null,
    updated_at      timestamptz   not null,
    created_by      varchar(100)  not null,
    updated_by      varchar(100)  not null,
    version         bigint        not null default 0,
    constraint pk_product_variants primary key (id),
    constraint uq_product_variants_sku unique (sku),
    constraint fk_product_variants_product_id foreign key (product_id) references products (id),
    constraint ck_product_variants_price check (price is null or price > 0)
);
create index ix_product_variants_product_id on product_variants (product_id);
create unique index uq_product_variants_option on product_variants
    (product_id, coalesce(lower(size_label), ''), coalesce(lower(color_label), ''));

create table product_images (
    id                bigint generated always as identity,
    product_id        bigint        not null,
    stored_file_id    bigint        not null,
    file_public_id    uuid          not null,
    variant_id        bigint,
    alt_text          varchar(150),
    display_order     integer       not null default 0,
    created_at        timestamptz   not null,
    constraint pk_product_images primary key (id),
    constraint fk_product_images_product_id foreign key (product_id) references products (id),
    constraint fk_product_images_stored_file_id foreign key (stored_file_id) references stored_files (id),
    constraint fk_product_images_variant_id foreign key (variant_id) references product_variants (id) on delete set null
);
create index ix_product_images_product_id on product_images (product_id);

-- What a customer must or may provide when personalising a product (Module 3 collects the values).
create table customization_field_defs (
    id              bigint generated always as identity,
    product_id      bigint        not null,
    field_key       varchar(40)   not null,
    label           varchar(80)   not null,
    field_type      varchar(20)   not null,
    required        boolean       not null default false,
    max_length      integer,
    options         varchar(1000),
    help_text       varchar(200),
    display_order   integer       not null default 0,
    constraint pk_customization_field_defs primary key (id),
    constraint fk_customization_field_defs_product_id foreign key (product_id) references products (id) on delete cascade,
    constraint uq_customization_field_defs_key unique (product_id, field_key),
    constraint ck_customization_field_defs_type check (field_type in ('TEXT', 'LONG_TEXT', 'IMAGE_UPLOAD', 'SELECT', 'DATE', 'NUMBER')),
    constraint ck_customization_field_defs_max_length check (max_length is null or max_length between 1 and 2000)
);

-- The shop's product categories (business configuration from the approved design, not sample products).
insert into categories (name, slug, description, display_order, active, created_at, updated_at, created_by, updated_by)
values
    ('Teddy Bears', 'teddy-bears', 'Cuddly teddy bears in many sizes and colours.', 1, true, now(), now(), 'system', 'system'),
    ('Soft Toys', 'soft-toys', 'Soft toys for every age.', 2, true, now(), now(), 'system', 'system'),
    ('Gift Boxes', 'gift-boxes', 'Ready-made and custom gift boxes.', 3, true, now(), now(), 'system', 'system'),
    ('Ribbon Bouquets', 'ribbon-bouquets', 'Ribbon and flower bouquets.', 4, true, now(), now(), 'system', 'system'),
    ('Chocolates', 'chocolates', 'Chocolates and sweet treats.', 5, true, now(), now(), 'system', 'system'),
    ('Customized Mugs', 'customized-mugs', 'Mugs printed with your words or photos.', 6, true, now(), now(), 'system', 'system'),
    ('Photo Frames', 'photo-frames', 'Photo frames, plain or personalised.', 7, true, now(), now(), 'system', 'system'),
    ('Customized Cakes', 'customized-cakes', 'Custom cakes for nearby delivery only.', 8, true, now(), now(), 'system', 'system'),
    ('Seasonal Gifts', 'seasonal-gifts', 'Special packages for seasons and celebrations.', 9, true, now(), now(), 'system', 'system'),
    ('Other Gifts', 'other-gifts', 'Wrapping, cards and other little extras.', 10, true, now(), now(), 'system', 'system');
