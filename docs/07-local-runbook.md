# ThreadKeeper Local Runbook

## 1. What Works Now

Current local flow:

1. create provider connection
2. run bridge-backed import
3. inspect imported threads and source sessions
4. let the notification scheduler evaluate rules and dispatch queued notifications
5. manually trigger evaluation or dispatch only when needed

## 1-1. Network Exposure

There is no authentication. ThreadKeeper is a single-user local tool, so every
component listens on loopback only and is unreachable from the network:

- API: `server.address` is `127.0.0.1` (`THREADKEEPER_BIND_ADDRESS` overrides)
- Web: `next dev` / `next start` run with `-H 127.0.0.1`
- Postgres: published as `127.0.0.1:5432:5432`, since it uses the default
  development credentials

Both `http://localhost:3000` and `http://127.0.0.1:3000` are accepted as
browser origins; `threadkeeper.web.allowed-origins` overrides that list.

Loopback binding does not stop DNS rebinding, where a page the user opened
points its own name at 127.0.0.1 and calls the API as same-origin. The API
therefore answers `403 HOST_NOT_ALLOWED` unless the `Host` header is
`localhost`, `127.0.0.1` or `[::1]` (any port);
`threadkeeper.web.allowed-hosts` overrides that list. Call the API by one of
those names, from scripts and other tools too.

Only widen `THREADKEEPER_BIND_ADDRESS` if you have put an authenticating proxy
in front — the API grants full read and write access, including the manual
evaluation and dispatch endpoints, to anyone who can reach it.

## 1-2. Log Rotation

The LaunchAgents append their stdout to `~/Library/Logs/threadkeeper`, which
grows without limit. `scripts/rotate-logs.sh` caps that, and `start.sh` and
`start-web.sh` both call it before handing stdout to the long-running process.

| Variable | Default | Meaning |
| --- | --- | --- |
| `THREADKEEPER_LOG_DIR` | `$HOME/Library/Logs/threadkeeper` | Where the `.log` files live |
| `THREADKEEPER_LOG_MAX_BYTES` | `10485760` (10 MiB) | Rotate a log once it exceeds this |
| `THREADKEEPER_LOG_KEEP` | `5` | Archives kept per log; older ones are pruned |

A rotated log is **copied to a gzip archive and then truncated in place**, not
renamed. launchd holds the file open in append mode, so renaming it would leave
launchd writing into an archive nobody reads, and deleting it would silently
discard every later line until the agent restarts. The cost is that a handful
of lines written between the copy and the truncate are lost.

Rotation only runs at boot. A machine left up for weeks keeps appending to one
file until it next restarts; run the script by hand if you need it sooner:

```bash
./scripts/rotate-logs.sh
```

A rotation failure never blocks startup — the start scripts log it and carry
on.

`scripts/rotate-logs.test.sh` covers this, and CI runs it along with
shellcheck.

## 1-3. Turning It Off

Nothing outside ThreadKeeper needs the database: Codex and Claude keep writing
their session files, and the next import picks up whatever happened while it
was off. Notifications are the exception -- the scheduler only evaluates and
dispatches while the API and database are up, so nothing is sent in between.

The web's **끄기** button (right end of the nav bar) stops the web, postgres,
then the API. It calls `POST /api/v1/system/shutdown`, which answers `202` and
a second later runs `scripts/stop.sh`. From a terminal, run the script itself:

```bash
./scripts/stop.sh
```

The API goes last because the button runs the script from inside the API, and
unloading the API kills its children. The endpoint only accepts
`application/json`: that forces a browser to preflight a cross-origin call, so
the CORS origin list keeps other sites from posting to it. An API started by
hand with `./gradlew bootRun` is not a LaunchAgent and keeps running.

Everything comes back at the next login. To start it without logging out, load
the agents again -- the API's `start.sh` starts postgres first:

```bash
launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/com.threadkeeper.api.plist
```

```bash
launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/com.threadkeeper.web.plist
```

`scripts/stop.test.sh` checks the order with fake `launchctl` and `docker`.

## 2. Start API

From `threadkeeper-api`:

```bash
./gradlew bootRun
```

Default expected database:

- database: `threadkeeper`
- username: `threadkeeper`
- password: `threadkeeper`

## 3. Configure Discord Webhook

Set:

```bash
export THREADKEEPER_DISCORD_WEBHOOK_URL="https://discord.com/api/webhooks/xxx"
export THREADKEEPER_NOTIFICATION_EVALUATION_DELAY_MS=60000
export THREADKEEPER_NOTIFICATION_DISPATCH_DELAY_MS=30000
```

Then start the API in the same shell.

Scheduler defaults:

- evaluate enabled rules every 60 seconds
- dispatch queued notifications every 30 seconds
- `INACTIVITY` alerts dedupe within the rule threshold window
- `DAILY_BRIEFING` dedupes per thread per day

### What the messages look like

Each notification is rendered for a human rather than posted as raw JSON. The
content follows `docs/03-mvp-screens-and-features.md` section 5:

```
⏰ **Idle 3h — Fix drift scoring**
`threadkeeper`

Intent: Make drift detection use intent-term coverage
Next action: Ship the evaluator
```

```
✅ **Completed — Wire the handoff composer**
`threadkeeper` · 2026-09-04 15:49 KST

Intent: Let a thread be handed to another provider without losing context
Done when: Draft round-trips through the API

Follow-up: a next action is still pinned — "Save and finalize a draft".
Clear it, or open a new thread for what is left.
```

```
⚠️ **Drifting 82% off intent — Tune the drift threshold**
`threadkeeper`

Original goal: Decide the score at which a thread counts as drifting
Working on now: Rewrite the Discord dispatcher
```

Thread fields are read at dispatch time, so a message reflects the thread as
the reader will find it. Facts that only existed when the event was queued --
how long it had been idle, which handoff became ready -- come from the stored
payload, since they cannot be recovered later.

A ready handoff is queued under the `DRIFT_ALERT` rule type, so the payload
rather than the event type decides which of the two a message describes:

```
🔀 **Handoff ready — Wire the handoff composer**
`threadkeeper`

Next action: Save and finalize a draft
```

The briefing sends one message per thread rather than a single combined
digest, because a notification event belongs to one thread.

Discord rejects a body over 2000 characters while an intent may be stored up
to 4000, so long fields are truncated.

## 4. Create Provider Connection

```bash
curl -sS -X POST http://localhost:8080/api/v1/provider-connections \
  -H 'Content-Type: application/json' \
  -d '{
    "provider": "CODEX",
    "accountLabel": "default",
    "homePath": "/path/to/.codex/sessions"
  }'
```

## 5. Run End-To-End Import

Source-reviewed on 2026-10-05. Replace the example path with your bridge
directory and `1` with the connection ID returned above. For a CODEX connection,
`homePath` is forwarded as `--codex-home`: use the sessions root, not the user home.

For Codex and Claude connections, this calls:

- `threadkeeper-api`
- `agent-state-migrator-bridge`
- direct Codex and Claude session collectors (no migrator required)

This POST reads personal session files and persists imported data. It is an
operational action, not a documentation check. Each connection imports its own provider only. Its `homePath` is forwarded as
`--codex-home` for Codex or `--claude-home` for Claude. Blank paths use the provider defaults.

```bash
curl -sS -X POST http://localhost:8080/api/v1/provider-connections/1/imports/run \
  -H 'Content-Type: application/json' \
  -d '{
    "bridgePath": "/path/to/threadkeeper/agent-state-migrator-bridge",
    "profile": "full",
    "target": "codex",
    "includeSensitive": false
  }'
```

## 6. Inspect Imported State

Other targets require `migratorPath` and depend on the external migrator's actual
support. See [provider import](reference/provider-import.md). `includeSensitive`
does not guarantee redaction of every secret in directly read session text.

Threads:

```bash
curl -sS http://localhost:8080/api/v1/threads
```

Dashboard:

```bash
curl -sS http://localhost:8080/api/v1/dashboard/today
```

Briefing:

```bash
curl -sS http://localhost:8080/api/v1/dashboard/briefing
```

## 6-1. Generate Handoff Draft

This creates a persisted `DRAFT` handoff using:

- thread original intent
- latest snapshot summary, blockers, next action
- latest imported source session

```bash
curl -sS -X POST http://localhost:8080/api/v1/threads/1/handoffs/draft \
  -H 'Content-Type: application/json' \
  -d '{
    "targetProvider": "CLAUDE",
    "reasonHint": "Architecture review and next-step handoff"
  }'
```

## 7. Create Notification Rules

### Inactivity rule

```bash
curl -sS -X POST http://localhost:8080/api/v1/notification-rules \
  -H 'Content-Type: application/json' \
  -d '{
    "ruleType": "INACTIVITY",
    "enabled": true,
    "channel": "DISCORD",
    "thresholdMinutes": 60,
    "scheduledTime": null,
    "configJson": "{}"
  }'
```

### Completion rule

```bash
curl -sS -X POST http://localhost:8080/api/v1/notification-rules \
  -H 'Content-Type: application/json' \
  -d '{
    "ruleType": "COMPLETION",
    "enabled": true,
    "channel": "DISCORD",
    "thresholdMinutes": null,
    "scheduledTime": null,
    "configJson": "{}"
  }'
```

## 8. Queue Notifications

Automatic evaluation and dispatch now run in the background. These manual endpoints are still useful for testing.

Evaluate rules immediately:

```bash
curl -sS -X POST http://localhost:8080/api/v1/notification-events/evaluate
```

Mark thread complete:

```bash
curl -sS -X PATCH http://localhost:8080/api/v1/threads/1/status \
  -H 'Content-Type: application/json' \
  -d '{
    "status": "COMPLETED"
  }'
```

List queued events:

```bash
curl -sS http://localhost:8080/api/v1/notification-events
```

## 9. Dispatch Notifications

Dispatch immediately instead of waiting for the scheduler:

```bash
curl -sS -X POST http://localhost:8080/api/v1/notification-events/dispatch
```

If webhook delivery succeeds, queued events move to `SENT`.

## 9-1. Drift Detection

Drift is recomputed automatically whenever a thread's activity changes -- a new
snapshot, or an import -- and can be triggered directly:

```bash
curl -sS -X POST http://localhost:8080/api/v1/threads/1/drift-evaluation
```

The score is the share of the original intent's terms that no longer appear in
recent activity, so `100` means nothing of the original wording survives:

```json
{
  "threadId": 1,
  "conclusive": true,
  "driftScore": 100.00,
  "driftStatus": "DRIFTING",
  "explanation": "0 of 5 intent terms still present in recent activity."
}
```

`conclusive` is `false` when there is nothing to compare yet -- a thread with no
recorded activity, or an intent made only of stop words. The stored status is
left untouched in that case, so a new thread is never reported as drifting.

Tunable via environment variables:

- `THREADKEEPER_DRIFT_ENABLED` (default `true`)
- `THREADKEEPER_DRIFT_THRESHOLD` (default `60`) -- score at or above which a thread is `DRIFTING`
- `THREADKEEPER_DRIFT_RECENT_SNAPSHOTS` (default `3`)
- `THREADKEEPER_DRIFT_RECENT_SESSIONS` (default `5`)

Because only the most recent snapshots count, returning to the original topic
clears the warning on the next evaluation.

## 10. Current Gaps

- no auth or admin guard around manual evaluation and dispatch endpoints yet
- the migration test runs on H2 in PostgreSQL mode, so it catches missing or
  mistyped columns but not Postgres-specific SQL; that needs Testcontainers
- daily briefing still uses simple `HH:mm` equality instead of a richer recurrence model
- drift alert dedupe is fixed at a 60 minute window for now
- thread merge heuristics are still basic compared with real multi-session workflows
- drift scoring is lexical, so it does not recognise synonyms or verb tenses
  ("implement" and "implemented" are different terms)
- log rotation runs only at boot, so a long-running machine keeps appending to
  one file until it is restarted or the script is run by hand
- the daily briefing sends one message per thread rather than one digest naming
  the top three, since an event belongs to a single thread
- desktop and email channels are still no-op dispatchers, so only Discord
  actually renders a message

## Automatic imports and recovery

Automatic imports remain opt-in (`THREADKEEPER_IMPORT_ENABLED=true`). The first
check runs 10 seconds after startup, then hourly. Each eligible connection imports
only its own provider. `THREADKEEPER_IMPORT_TARGET` defaults to `codex,claude`;
`THREADKEEPER_IMPORT_CONNECTION_ID=0` selects all eligible connections (positive
values restrict it to one). The default staleness threshold is 1 hour.
Failures are recorded without blocking other connections and ERROR connections
are retried on later ticks. Manual imports also persist failures.

`GET /api/v1/import-status` reports the effective enabled flag, check interval,
and eligible connections with their last successful import and error. The web
shows this on every page, refreshes it every minute and when the tab regains focus.
Two missed check intervals produce a delay warning.

Before repairing existing imports, stop the API and create a PostgreSQL custom
format dump. Restore it into a separate database to verify both the backup and
cleanup. Retain threads with manual notes, actions, status changes, or handoffs.
Historical conversations from old backup roots are retained; only clearly
unrelated fixtures, OpenClaw sessions, and legacy configuration aggregates are
cleanup candidates. Never use the full reset endpoint for this recovery.

For local LaunchAgent operation, put non-secret import settings in its
EnvironmentVariables and reload the API agent. `start.sh` also sources `.env`;
verify the effective status endpoint after restarting.
