create table organizations (
    id         uuid primary key,
    name       varchar(100) not null,
    created_at timestamptz  not null
);

create table users (
    id            uuid primary key,
    org_id        uuid         not null references organizations (id),
    email         varchar(254) not null,
    password_hash varchar(100) not null,
    role          varchar(10)  not null check (role in ('OWNER', 'MEMBER')),
    created_at    timestamptz  not null,
    removed_at    timestamptz
);
-- Removed members are kept, so their email can be added again later
create unique index users_email_active_key on users (email) where removed_at is null;
create index users_org_idx on users (org_id);

create table refresh_tokens (
    id                uuid primary key,
    user_id           uuid        not null references users (id),
    org_id            uuid        not null references organizations (id),
    family_id         uuid        not null,
    token_hash        varchar(64) not null unique,
    expires_at        timestamptz not null,
    family_expires_at timestamptz not null,
    used_at           timestamptz,
    revoked_at        timestamptz,
    created_at        timestamptz not null
);
create index refresh_tokens_family_idx on refresh_tokens (family_id);
create index refresh_tokens_user_idx on refresh_tokens (user_id);

create table api_keys (
    id         uuid primary key,
    org_id     uuid         not null references organizations (id),
    name       varchar(100) not null,
    key_prefix varchar(20)  not null,
    key_hash   varchar(64)  not null unique,
    created_by uuid         not null references users (id),
    created_at timestamptz  not null,
    revoked_at timestamptz
);
create index api_keys_org_idx on api_keys (org_id);

create table routes (
    id                    uuid primary key,
    org_id                uuid          not null references organizations (id),
    path                  varchar(200)  not null,
    target_url            varchar(2000) not null,
    methods               varchar(60)   not null,
    rate_limit_per_minute integer       not null check (rate_limit_per_minute > 0),
    enabled               boolean       not null,
    version               bigint        not null,
    created_at            timestamptz   not null,
    updated_at            timestamptz   not null,
    constraint routes_org_path_key unique (org_id, path)
);
