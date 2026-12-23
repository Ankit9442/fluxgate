# fluxgate
Plug-play-api-gateway

## Run locally
Needs JDK 21 (`JAVA_HOME` must point to it), Node 24 and Docker.

```bash
cp .env.example .env          # then set POSTGRES_PASSWORD, JWT_PRIVATE_KEY and the two service tokens (see below)
docker compose up -d
./mvnw -B verify
```

The services read environment variables, not `.env`, so export it first (bash or Git Bash):

```bash
set -a; source .env; set +a
java -jar gateway/target/gateway-0.0.1-SNAPSHOT.jar                        # :8080
java -jar user-service/target/user-service-0.0.1-SNAPSHOT.jar              # :8081
java -jar analytics-service/target/analytics-service-0.0.1-SNAPSHOT.jar    # :8082
```

Run each service in its own terminal. Health is at `/actuator/health`.

## JWT signing key (user-service)

user-service will not start without `JWT_PRIVATE_KEY`: an RSA private key (2048 bits or more) as one
line of base64. Generate your own and keep it in `.env`, which is git-ignored. Never commit it.

PowerShell, using the OpenSSL that ships with Git for Windows (adjust the path if Git is elsewhere).
The key goes straight into `.env` without a separate key file:

```powershell
$openssl = "C:\Program Files\Git\usr\bin\openssl.exe"
$pem = & $openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048
$key = ($pem | Where-Object { $_ -notmatch '-----' }) -join ''
Add-Content .env "`r`nJWT_PRIVATE_KEY=$key"
```

Git Bash, macOS or Linux:

```bash
echo "JWT_PRIVATE_KEY=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 | grep -v -- ----- | tr -d '\r\n')" >> .env
```

To run user-service from PowerShell, load `.env` into the session first:

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item "env:$($name.Trim())" $value.Trim()
}
java -jar user-service/target/user-service-0.0.1-SNAPSHOT.jar
```

Changing the key makes existing access tokens invalid; clients get new ones by refreshing.

For local route targets such as `http://localhost:9000`, set `SSRF_ALLOWED_HOSTS=localhost`.

## Internal service credentials

Two random secrets of at least 32 characters, which must differ, protect user-service's `/internal/**`
endpoints:

| Variable | Needed by | Opens |
| --- | --- | --- |
| `FLUXGATE_INTERNAL_TOKEN` | gateway, user-service | API key and route lookup |
| `FLUXGATE_ANALYTICS_TOKEN` | analytics-service, user-service | only the "is this user still a member" check |

Neither is accepted where the other belongs. Put both in `.env`:

```bash
echo "FLUXGATE_INTERNAL_TOKEN=$(openssl rand -hex 32)" >> .env
echo "FLUXGATE_ANALYTICS_TOKEN=$(openssl rand -hex 32)" >> .env
```

## Calling an API through the gateway

Create a route (for example path `/orders`) and an API key in user-service, then:

```bash
curl -H "X-API-Key: fg_..." http://localhost:8080/orders/42
```

The route's path is replaced by its target URL, and the rest of the path and the query are appended.
The API key is not forwarded; `Authorization` is.

- **Rate limit:** per API key and route. Over the limit returns 429 with `Retry-After`.
- **Idempotency:** send `Idempotency-Key` to make retries safe. A repeat replays the stored response
  (`Idempotency-Replayed: true`); 422 means the key was used for a different request, 409 that the
  first one is still in progress or its response was too large to keep. Bodies are limited to 1 MB.
  "A different request" includes different `Authorization` or `Cookie` headers, so one caller cannot
  replay another's response. **Targets that authenticate with other custom headers are not covered:**
  two callers sharing an API key and an `Idempotency-Key`, with otherwise identical requests, would get
  the same stored response. Such callers must use distinct `Idempotency-Key` values, such as UUIDs.
  After a timeout or crash the outcome is unknown: the key is usable again after 60 seconds, so the
  target may run the request twice unless it also checks the key.
- **If Redis is down:** requests are not rate limited, and requests with `Idempotency-Key` get 503.
- **If user-service or Kafka is down:** cached keys and routes work for up to 60 seconds.

## Usage statistics

**These statistics can lose events. Do not use them for billing**, quotas or anything else that needs an
exact count.

The gateway publishes one event per request that reaches one of your routes, and analytics-service
(:8082) adds them up per minute. Call it with the access token from user-service:

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8082/api/analytics/summary
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8082/api/analytics/timeseries?interval=5m"
```

| Endpoint | Returns |
| --- | --- |
| `GET /api/analytics/summary` | totals for your organization and for each route |
| `GET /api/analytics/routes/{routeId}` | one route |
| `GET /api/analytics/timeseries` | points over time; optional `routeId` and `interval` (`1m` to `1d`) |

- `from` and `to` are ISO-8601 instants such as `2026-01-31T10:00:00Z`. The default is the last hour, the
  longest period 30 days, and periods are widened to whole minutes (in a timeseries, whole intervals).
- A timeseries has at most 1000 points; more is refused with 400. Intervals without requests are all zeros.
- `errorRate` is 5xx answers divided by requests. 4xx and 429 are counted separately.
- Percentiles come from a histogram and are within about 25% of the true value; above 60 s they read 60 s.
- Requests without a valid key or a matching route are not counted. 429s, idempotency replays and
  gateway errors are. 429s and clients that gave up (499) are left out of latency.
- Statistics are kept for 30 days.

**When events are lost:** the gateway never waits for Kafka. It buffers 10,000 events and drops what does
not fit or cannot be delivered within 30 seconds (metric `fluxgate.usage.dropped`, and a log line once a
minute). A gateway crash loses its buffer. If analytics-service is down, events wait in Kafka for 7 days.
The Kafka in `docker-compose.yml` has no volume, so recreating its container loses waiting events.

Records that cannot be processed go to the `fluxgate.usage.DLT` topic (kept 14 days): unreadable ones,
and events dated more than 5 minutes ahead or more than 7 days back. Keep the hosts' clocks in sync.
Replaying them is manual.

## Frontend

```bash
cd frontend
npm ci
npm start                     # http://localhost:4200
npm test -- --watch=false
```

The dashboard needs user-service on 8081 and analytics-service on 8082. The dev server proxies
`/api/analytics/` to analytics-service and the rest of `/api/` to user-service
(`frontend/proxy.conf.json`), so the browser sees one origin and the services need no CORS.

The access token is kept in memory only. A reload restores the session from the HttpOnly refresh
cookie, and the Web Locks API lets only one tab refresh at a time, so use `localhost` or HTTPS.

**Known limitation:** reloading while a token refresh is in flight can still sign you out on a slow
connection. The refresh request uses `keepalive`, so the browser still receives the new cookie, but
the reloaded page may send the old one before it arrives. The server treats that as a stolen token
and ends the session; log in again. A browser crash or a lost response can do the same.
If your browser rejects the Secure cookie on `http://localhost` (Safari may), start user-service
with `AUTH_COOKIE_SECURE=false`.
