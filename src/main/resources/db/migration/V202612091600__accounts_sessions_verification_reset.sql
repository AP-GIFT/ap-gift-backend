-- Module 1 (Accounts and Security, Issue #2): refresh sessions, phone verification and password reset.
-- Secrets are never stored in clear text: refresh and reset tokens are stored as SHA-256 hashes,
-- verification codes as HMAC-SHA256 values.

-- One row per signed-in browser/device. The refresh token rotates on every use; the previous
-- hash is kept so that re-use of an old token can be detected and the session revoked.
create table auth_sessions (
    id                   bigint generated always as identity,
    public_id            uuid         not null,
    user_id              bigint       not null,
    token_hash           varchar(64)  not null,
    previous_token_hash  varchar(64),
    rotated_at           timestamptz,
    created_at           timestamptz  not null,
    last_used_at         timestamptz  not null,
    idle_expires_at      timestamptz  not null,
    absolute_expires_at  timestamptz  not null,
    revoked_at           timestamptz,
    revoke_reason        varchar(40),
    user_agent           varchar(255),
    ip_address           varchar(45),
    constraint pk_auth_sessions primary key (id),
    constraint uq_auth_sessions_public_id unique (public_id),
    constraint uq_auth_sessions_token_hash unique (token_hash),
    constraint fk_auth_sessions_user_id foreign key (user_id) references users (id) on delete cascade
);
create index ix_auth_sessions_user_id on auth_sessions (user_id);
create index ix_auth_sessions_previous_token_hash on auth_sessions (previous_token_hash);

create table phone_verification_challenges (
    id            bigint generated always as identity,
    user_id       bigint       not null,
    phone         varchar(16)  not null,
    code_hash     varchar(64)  not null,
    created_at    timestamptz  not null,
    expires_at    timestamptz  not null,
    attempts      integer      not null default 0,
    max_attempts  integer      not null,
    consumed_at   timestamptz,
    invalidated_at timestamptz,
    constraint pk_phone_verification_challenges primary key (id),
    constraint fk_phone_verification_challenges_user_id foreign key (user_id) references users (id) on delete cascade,
    constraint ck_phone_verification_challenges_attempts check (attempts >= 0 and attempts <= max_attempts)
);
create index ix_phone_verification_challenges_user_id on phone_verification_challenges (user_id, created_at);

create table password_reset_tokens (
    id            bigint generated always as identity,
    user_id       bigint       not null,
    token_hash    varchar(64)  not null,
    created_at    timestamptz  not null,
    expires_at    timestamptz  not null,
    used_at       timestamptz,
    requested_ip  varchar(45),
    constraint pk_password_reset_tokens primary key (id),
    constraint uq_password_reset_tokens_token_hash unique (token_hash),
    constraint fk_password_reset_tokens_user_id foreign key (user_id) references users (id) on delete cascade
);
create index ix_password_reset_tokens_user_id on password_reset_tokens (user_id);
