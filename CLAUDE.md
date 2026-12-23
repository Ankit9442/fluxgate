# FluxGate
Plug-and-play API gateway. Organizations sign up, register their backend APIs, and call them
through the gateway with rate limiting, idempotency and usage analytics.

## Stack (do not change without asking)
- Java 21, Spring Boot 4.2.1, Spring Cloud 2026.0.1, Spring Security, Maven multi-module
- PostgreSQL 18 + Flyway, Redis 8, Apache Kafka (KRaft)
- Angular 22, Node 24
- Docker, GitHub Actions, images published to GHCR

## Layout
- pom.xml            parent POM (dependency management only), Maven wrapper at root
- common/            shared DTOs and event contracts only, no business logic
- ssrf-guard/        which IP addresses a route target may use; used by user-service and gateway
- gateway/           Spring Cloud Gateway (WebFlux). "Gate Engine" filters. No JPA, no blocking calls
- user-service/      orgs, users, login, API keys, route management (Spring MVC + JPA)
- analytics-service/ consumes usage events from Kafka, serves statistics (Spring MVC + JPA)
- frontend/          Angular dashboard
- <module>/Dockerfile  built with the repository root as context

## Architecture rules
- Package root: com.fluxgate.<module>
- Services never read each other's tables. One Postgres database, one schema and Flyway history per service.
- user-service owns routes. It publishes route-change events; the gateway caches routes in Redis
  and reloads without restart.
- Gateway publishes usage events to Kafka asynchronously. A Kafka outage must not fail requests.
- Rate limiting: atomic, in Redis, per API key and route. Return 429 with Retry-After.
- Idempotency: Idempotency-Key header scoped per organization. Atomic claim in Redis (SET NX + TTL);
  same key with a different body returns 422; a request still in progress returns 409.
- Analytics consumer is idempotent (dedupe on event id), with a dead-letter topic.
- Every query and endpoint is scoped to the caller's organization.

## Security
- This repository is PUBLIC. Never commit secrets. Config comes from environment variables; see .env.example.
- Passwords hashed with BCrypt. API keys stored hashed and shown once.
- Validate route target URLs to block SSRF (loopback, private and link-local addresses, metadata IPs),
  on save in user-service and at connect time in the gateway. The address rules live only in ssrf-guard;
  allow-list hosts for local development.
- Internal service endpoints (/internal/**) require the credential in FLUXGATE_INTERNAL_TOKEN.
- The gateway strips client-supplied internal identity headers.

## Commands
- Infra:    docker compose up -d
- Backend:  ./mvnw -B verify
- Frontend: cd frontend && npm ci && npm run build && npm test -- --watch=false

## How to work
- Plan first, wait for approval, then implement one phase at a time.
- Spring configuration uses application.properties (and application-<profile>.properties), never application.yml.
- Controller -> service -> repository. DTOs as records. Never expose entities.
- Errors use ProblemDetail (RFC 9457).
- Every feature gets tests; use Testcontainers for Postgres, Redis and Kafka.
- Run the build and tests before saying something is done. Report failures honestly.
- Spring Boot 4 differs from 3 (modular starters, Jackson 3). Check the docs, do not guess artifact names.
- Work on a feature branch. Do not push or merge without asking.
