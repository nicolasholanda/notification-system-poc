# Load tests

Two k6 scenarios. Both target the ingest API — the interesting part is what happens
*behind* it, on the queue and the workers.

## ingest.js — sustained write throughput

Registers recipients on two channels, then holds 200 notifications/s for a minute.
Ingest only writes rows and returns 202, so it stays fast regardless of how far
behind delivery is.

```bash
k6 run loadtest/ingest.js
k6 run -e BASE_URL=http://localhost:8080 -e RECIPIENTS=200 loadtest/ingest.js
```

Thresholds: ingest p95 < 150ms, p99 < 400ms, error rate < 1%.

The number worth watching is the one printed at teardown: the outbox backlog. On a
run of 12,001 notifications (24,002 attempts) it peaked around 6,000 and drained to
zero in about 30 seconds. That gap *is* the design — the API is bounded by a Postgres
insert, the workers are bounded by provider latency, and the queue absorbs the
difference instead of pushing it back to the caller.

## fanout.js — one event, every channel

Registers recipients on all three channels and fires a burst, so each notification
produces three delivery attempts. Checks that the fan-out is actually three wide,
then waits for the outbox to drain.

```bash
k6 run loadtest/fanout.js
k6 run -e RECIPIENTS=1000 loadtest/fanout.js
```

## Notes

- Start the infra first: `docker compose up -d`, then run the app.
- Both scripts read `BASE_URL`, so they work against a container or a remote host.
- Delivery throughput scales with `NOTIFICATION_DISPATCH_WORKERS`. The simulated
  providers sleep 5–40ms, so each worker is worth roughly 40 sends/s.

## Things worth trying

- `docker compose stop redis` mid-run. Ingest keeps returning 202 and the outbox
  grows; nothing is lost. Start Redis again and the backlog replays.
- Set `NOTIFICATION_PROVIDER_FAILURE_RATE=0.3` and watch `attempt_count` climb and
  the dead-letter stream fill: `redis-cli XLEN notifications.dead-letter`.
- Run two app instances against the same Redis. They join the same consumer group,
  so the stream partitions between them rather than double-sending.

## What these tests already caught

Running `ingest.js` at 200/s is what exposed two concurrency bugs that no unit or
integration test hit, because both need a real backlog to reproduce:

- **Duplicate sends.** The reclaim path re-delivered attempts that were still
  in flight, because the guard only skipped attempts in a *terminal* state.
  345 of 24,604 attempts (1.4%) were sent twice. Fixed with a visibility timeout:
  an `IN_FLIGHT` attempt is left alone until `notification.dispatch.visibility-timeout`
  has passed, so a healthy in-progress send is never duplicated but a dead worker's
  message is still recovered.
- **Notifications stuck in `DISPATCHING`.** Two workers finishing two attempts of the
  same notification each recomputed its status from a stale view of its siblings, so
  neither saw the other's success and the notification never reached `COMPLETED` —
  17 of 12,185 were wedged. Fixed by taking a row lock on the notification and
  recomputing from a fresh read of its attempts.

After both fixes, the same run gives 0 duplicates and 0 stuck notifications.
