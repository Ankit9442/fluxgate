# Claude Code prompts for FluxGate
Run one phase per session (`/clear` between phases). Press Shift+Tab until plan mode is on,
paste the prompt, review the plan, then approve. CLAUDE.md is loaded automatically.

## Phase 1 - Skeleton
Create branch feat/skeleton. Set up the Maven multi-module project from CLAUDE.md: parent POM,
Maven wrapper, common, gateway, user-service, analytics-service. Take dependency names from
start.spring.io for Spring Boot 4.2.1. Each service gets /actuator/health, environment-based
config and a context-load test. Scaffold the Angular 22 app in frontend/.
Done when: ./mvnw -B verify and the frontend build and tests pass, and each service starts
against docker compose. Show me the plan first.

## Phase 2 - User service
On branch feat/user-service build: organization signup, login with JWT access and refresh tokens,
roles OWNER and MEMBER, API keys (create, list, revoke), and CRUD for API routes (path, target URL,
methods, rate limit, enabled). Flyway migrations, ProblemDetail errors, SSRF validation.
Done when: Testcontainers tests cover the happy paths and one organization being unable to
read or change another's data. Show me the plan first.

## Phase 3 - Gate Engine
On branch feat/gate-engine build in gateway/: API key authentication, dynamic routing from
user-service routes cached in Redis and refreshed by Kafka events, rate limiting, idempotency
as specified in CLAUDE.md, timeouts and a circuit breaker.
Decide with me first: what happens when Redis is down (reject or allow).
Done when: tests cover route changes without restart, concurrent requests over the limit,
and concurrent duplicate Idempotency-Keys. Show me the plan first.
Also: throttle failed logins in user-service using Redis, and re-check SSRF rules in the gateway at
connect time (every resolved address, no redirects), because DNS can change after a route is saved.

## Phase 4 - Analytics
On branch feat/analytics: the gateway publishes a usage event per request without blocking it;
analytics-service consumes, deduplicates, aggregates by minute, and exposes request count,
error rate and latency percentiles per organization and route.
Done when: tests prove redelivered events are not counted twice. Show me the plan first.

## Phase 5 - Dashboard
On branch feat/dashboard build in frontend/: signup, login, route management, API keys and
analytics charts. Standalone components, signals, lazy routes, auth interceptor.
Done when: build and tests pass and you have listed the manual checks for me. Show me the plan first.

## Phase 6 - Docker and release
On branch feat/docker add multi-stage, non-root Dockerfiles for gateway, user-service,
analytics-service and frontend (Nginx), all built from the repository root; add .dockerignore;
add the four apps to docker-compose.yml under the profile "apps" with health-based depends_on.
Also: add a trusted-proxy setting for client IPs (gateway and user-service use the connection address
for their limits, so behind a proxy every client looks the same; trust forwarded headers only from the
proxy), and Nginx must never expose /internal.
Nginx needs the same API routing as the dev proxy (frontend/proxy.conf.json): /api/analytics/ to
analytics-service and the rest of /api/ to user-service, both with the trailing slash, and Angular
routes such as /api-keys falling back to index.html.
Done when: `docker compose --profile apps up --build` serves a signup-to-proxied-request flow,
and README explains how to run it. Show me the plan first.

## Reusable prompts
- Review: Review the diff against main for security, concurrency and organization-isolation bugs.
  List findings with file and line. Do not change code yet.
- Debug: Here is the error: <paste>. Find the root cause and explain it before fixing.
  Add a test that fails without the fix.
- Learn: Explain the design of what you just built, the trade-offs, and five interview
  questions about it.
