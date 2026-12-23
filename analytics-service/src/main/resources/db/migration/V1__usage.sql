-- Event ids already counted. Kept longer than the oldest event that is still accepted.
create table processed_events (
    event_id     uuid primary key,
    processed_at timestamptz not null
);
create index processed_events_processed_at_idx on processed_events (processed_at);

create table route_minute_stats (
    org_id          uuid        not null,
    route_id        uuid        not null,
    minute          timestamptz not null,
    requests        bigint      not null,
    client_errors   bigint      not null,
    server_errors   bigint      not null,
    rate_limited    bigint      not null,
    -- Counts per latency bucket, see LatencyBuckets. Changing the buckets needs a migration.
    latency_buckets bigint[]    not null,
    primary key (org_id, route_id, minute)
);
create index route_minute_stats_org_minute_idx on route_minute_stats (org_id, minute);
create index route_minute_stats_minute_idx on route_minute_stats (minute);
