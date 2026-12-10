-- File bytes kept in the database (APP_STORAGE_TYPE=database, the default), so every backend that uses the same
-- database can serve every uploaded image, whoever uploaded it. Metadata stays in stored_files.
create table stored_file_contents (
    storage_key  varchar(200)  not null,
    content      bytea         not null,
    created_at   timestamptz   not null default now(),
    constraint pk_stored_file_contents primary key (storage_key)
);
