# notification-system-poc

A distributed notification system, built as a working POC for the notification design
in *System Design Interview* (Alex Xu), Ch. 10.

The point isn't sending email. It's having a real system where the async delivery
problems actually show up and can be measured: what happens to in-flight work when the
broker dies, what at-least-once delivery really costs you, and how a queue behaves when
producers outrun consumers.

## How it works

**Ingest** — `POST /api/v1/notifications` looks up the recipient's enabled channels,
then writes the notification, one delivery attempt per channel, and one outbox event
per attempt — all in a single transaction. Returns `202` immediately. Nothing is sent
on the request thread.

**Publish** — a scheduled publisher polls unpublished outbox rows with
`FOR UPDATE SKIP LOCKED` (so publishers can scale out), pushes them onto a Redis
Stream, and marks them published in the same transaction. If Redis is unreachable the
transaction rolls back and the rows simply stay unpublished until it comes back.

**Dispatch** — worker threads read the stream through a consumer group. Each message
is deduplicated, delivered through the channel's provider, then acknowledged. Failures
are retried with exponential backoff and jitter; anything that exhausts its attempts or
fails permanently goes to a dead-letter stream with the original payload attached.

**Retries ride the pending list.** A failed message is deliberately *not* acknowledged,
so it stays in the consumer group's pending entries and gets reclaimed by `XCLAIM`
after an idle period. Redis Streams has no delayed delivery, so the schedule lives in
Postgres: `next_attempt_at` decides whether a reclaimed message is actually due yet.

Postgres is the source of truth for delivery state. Redis is the transport.

## Stack

Java 21 · Spring Boot 3.5 · PostgreSQL 16 + Flyway · Redis 7 Streams · Maven ·
JUnit 5 + Mockito · Testcontainers · k6 · Docker Compose

## API

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/v1/notifications` | Submit one. Body: `{"recipientId","eventType","title","body","channels"?}` → `202` |
| `GET` | `/api/v1/notifications/{id}` | Notification plus per-channel delivery state |
| `GET` | `/api/v1/notifications/stats` | Current outbox backlog |
| `GET` | `/api/v1/recipients/{id}/preferences` | A recipient's channels |
| `PUT` | `/api/v1/recipients/{id}/preferences/{channel}` | Add or update one, including opting out |
| `GET` | `/actuator/health` | Health, including Postgres and Redis |

Omit `channels` to fan out to everything the recipient has enabled; pass it to narrow
the selection. A disabled channel is never targeted either way. Errors come back as a
consistent JSON payload — `400` for a malformed request, `404` for an unknown
notification, `422` for a recipient with no reachable channel.

## Running it

```bash
docker compose up -d
./mvnw spring-boot:run
```

```bash
curl -X PUT localhost:8080/api/v1/recipients/alice/preferences/EMAIL \
  -H 'Content-Type: application/json' \
  -d '{"destination":"alice@example.com","enabled":true}'

curl -X POST localhost:8080/api/v1/notifications \
  -H 'Content-Type: application/json' \
  -d '{"recipientId":"alice","eventType":"ORDER_SHIPPED","title":"Shipped","body":"Tracking BR1"}'

curl localhost:8080/api/v1/notifications/<id>
```

Tests: `./mvnw test` for unit tests, `./mvnw verify` to also run the integration tests
(Testcontainers, so Docker needs to be running).

The providers are simulated: they sleep for a configurable latency, reject malformed
destinations permanently, and fail a configurable fraction of sends transiently.
`NOTIFICATION_PROVIDER_FAILURE_RATE` is the dial that makes the retry machinery visible.
Everything else is in `application.yml` and overridable by environment variable — see
`.env.example`.

## Load testing

```bash
k6 run loadtest/ingest.js   # 200 notifications/s for a minute
k6 run loadtest/fanout.js   # one event, three channels each
```

See `loadtest/README.md`. On a single instance with 8 workers, ingest held 200/s at
p95 ≈ 16ms while the outbox backlog climbed to ~6,000 and drained to zero about 30
seconds after the run — 12,001 notifications, 24,002 delivery attempts, none lost.

That gap is the whole point. Ingest costs a Postgres insert; delivery costs whatever
the provider costs. The queue absorbs the difference instead of pushing it back at the
caller as latency or a 503.

## What load testing actually caught

Two bugs survived 36 unit and integration tests and only appeared under a real backlog:

- **1.4% of attempts were delivered twice.** The reclaim path only skipped attempts in
  a terminal state, so it re-delivered ones that were still in flight. A visibility
  timeout fixed it — an `IN_FLIGHT` attempt is left alone until it's plausibly dead.
- **17 notifications wedged in `DISPATCHING`** with every attempt delivered. Two workers
  finishing sibling attempts each recomputed the parent's status from a stale view and
  neither saw the other. Fixed with a row lock and a fresh read.

Both are the ordinary hazards of at-least-once delivery with concurrent consumers, and
neither is visible until producers outrun consumers. That's the argument for building
the thing instead of drawing it.

## Capacity estimation

Working from the book's ballpark — roughly 20M notifications a day across push, SMS,
and email:

- ~230 notifications/s average, call it 1,200/s at peak
- Fan-out of 2–3 channels puts delivery at ~3,000 attempts/s peak
- At ~40 sends/s per worker (5–40ms provider latency), that's ~75 workers
- Delivery state at ~300 bytes/attempt: ~18 GB/day, so attempts need a retention policy
  the way the notifications themselves don't

The bottleneck is never ID generation or the queue — Redis Streams will take far more
than this on one node. It's provider concurrency and how much delivery history you keep.

## Things worth trying

- `docker compose stop redis` mid-run. Ingest keeps answering `202`, the outbox grows,
  and nothing is lost — start it again and the backlog replays.
- Set `NOTIFICATION_PROVIDER_FAILURE_RATE=1.0` and watch an attempt climb to
  `max-attempts` and land in `notifications.dead-letter` with its payload intact.
- Run two instances against the same Redis. They join one consumer group, so the stream
  partitions between them instead of double-sending.
- Drop `NOTIFICATION_DISPATCH_WORKERS` to 1 and re-run `ingest.js` to watch the backlog
  stop draining.
