# Architecture

```
                    ┌──────────────── leader only ────────────────┐
                    │                                               │
  commands table ──▶│ Simulation loop ──▶ Kafka: thermaroute.readings ──┐
                    │   (the world)    └▶ Kafka: thermaroute.events ◀──┼── Excursion detector
                    │                                               │   │   (Kafka Streams, exactly once)
                    │ Forecast service ─────────▶ events            │   │
                    │ Duty rounds (escalation, silent trackers)     │   │
                    └───────────────────────────────────────────────┘   │
                                                                        │
  every server:  Reading writer ◀── readings ───────────────────────────┘
                 Event recorder ◀── events
                       │
                       ▼
                 TimescaleDB: shipments, legs, readings*, forecasts*, audit_log, alerts, reports, commands
                       ▲                                    (* hypertables)
                       │
                 REST API ◀── dashboard (React)
```

## Two sides that never share state

The **simulator** is the world. It knows where every shipment really is and the true state of every container:
how much of its packs has melted, how well this particular box was packed. It keeps that truth in its own table,
`world_state`. It moves in whole simulated minutes, however the real seconds between its steps fall, so a day
plays out the same every time it is replayed, unless someone changes a shipment's plan.

**ThermaRoute** is the system being demonstrated, and it knows only what a real one would: tracker readings, and
what the airline reports. Its tables (`shipments`, `readings`, `forecasts`, `audit_log`, `alerts`) are built from
Kafka messages, and its forecasts start from its own estimate of each container, worked out from readings. Nothing
in ThermaRoute reads `world_state`, and its forecasts see flights only as they were known at the time
(`Flight.asKnownAt`): a delay is unknown until the flight leaves, a cancellation until the airline announces it.

When ThermaRoute, or a person, decides to hold or rebook a shipment, it writes to the `commands` table, as it would
send a message to the handlers. The simulator applies it at its next step, if it is still possible.

Anything ThermaRoute decides is saved only once Kafka has confirmed the message that records it: a new run's
bookings, a change of plan with who chose it, a change of risk, a written report. If Kafka can't take the message,
nothing is saved, and the change is tried again (or, for a person, the API answers 503). So the audit trail never
misses a decision that was acted on.

## The flow of a reading

1. Every five simulated minutes, the simulator takes a reading from each tracker. One in a hundred is held back
   and sent late, one in two hundred is sent twice, and three trackers in ten keep their readings while flying
   and send them all on landing.
2. The simulator sends the tick's readings and events to Kafka, waits for Kafka to confirm them, then saves its
   state. If saving fails, the next tick starts again from the last saved state and sends the same messages again,
   with the same sequence numbers and event ids, so nothing downstream counts them twice.
3. The **excursion detector**, a Kafka Streams application, keeps a monitor for each shipment in a state store.
   It puts readings back in order by sequence number, waits for one that is late, gives up on it after six later
   readings and reports it missing, and drops repeats. It reports when a shipment leaves or re-enters its range,
   when half or all of its allowed time out of range is used, and when it passes a hard limit. Exactly-once
   processing means a reading's effect on the monitor, the events it causes, and the record of having read it
   are committed together.
4. The **reading writer** stores readings, one statement per shipment per batch, skipping any already stored, and
   updates the container estimate.
5. The **event recorder** appends each event to its shipment's audit trail, and, only if it was new, updates the
   shipment's view and opens or closes alerts, all in one transaction.

A consumer batch that fails, for example because the database is briefly unavailable, is retried with growing
waits until it succeeds. Nothing is skipped, because a skipped reading or event would be missing from the record
for good.

## The audit trail

Each entry's hash is the SHA-256 of the previous entry's hash, its position, event id, kind, time, and details.
PostgreSQL computes it from the stored row, so verifying (`GET /api/shipments/{id}/audit/verify`) recomputes
exactly what was hashed. Changing or removing any entry breaks its hash and every hash after it; removing entries
from the end is caught by comparing with `audit_heads`, which records the last entry.

Appends to one shipment's trail are serialized by locking its row in `audit_heads`. An event's id is a UUID made
from the shipment, kind and what makes it unique, so the same event sent twice has the same id and is recorded
once.

Someone able to rewrite the whole database could rewrite every hash too. That is why each deviation report quotes
the trail's latest hash: a report that has been sent on pins the trail as it was.

## Leadership and failover

The simulation, forecasts and alert escalation must each run once. The server that holds a PostgreSQL advisory
lock, on a connection it keeps open, runs them. If that server stops, its connection closes, the lock is released,
and another server takes it within two seconds. The new leader loads the run from the database and carries on from
the last saved tick.

Consuming Kafka needs no leader: every server is in the same consumer groups, and Kafka shares the six partitions of
each topic among them. Messages are keyed by shipment, so one shipment's messages stay in order on one partition.

## Alerts

| Kind | Opened by | Severity | Closed by |
|---|---|---|---|
| Excursion | Leaving the range | High | Back in range, or delivered |
| Stability | Half of the allowed time used | High | Ruined, or delivered |
| Ruined | Allowance used up, or a hard limit crossed | Critical | Acknowledgement only |
| Risk | Forecast at risk (high) or critical | High or critical | Forecast back to watch or on track |
| Disruption | Flight cancelled, connection missed | Medium | Rebooked |
| Stranded | No flight found in 30 hours | Critical | Delivered |
| Data gap | Readings that never arrived | Medium | Delivered |
| Tracker silent | No reading for 30 minutes, outside flights for trackers that buffer | Medium | Readings resume |

Each shipment has at most one open alert of each kind; a more severe repeat raises it. An alert goes first to the
station agent at the airport. If nobody acknowledges it in time (10 simulated minutes for critical, 15 for high, 30
for medium), it goes to the duty manager, then to quality assurance. Every step is in the audit trail.

## Forecasting at scale

A forecast plays out 300 trips of up to 48 hours in ten-minute steps. It takes about 15 ms on a laptop (median;
95th percentile about 60 ms), and a round forecasts up to 200 shipments in parallel across the cores. Option
forecasts reuse the same random draws for each choice: draws are seeded by sample and flight, so a flight's delay
in sample 17 is the same whichever option includes it.

## The dashboard

The React dashboard draws everything from one document: a run's export (`GET /api/runs/{id}/export`), with each
shipment's legs, readings every 15 minutes, forecasts, the audit events of every shipment, and the alerts. From that
it rebuilds the state at any minute, so the same code plays a recording on the demo site and follows a live run,
fetching the export again every five seconds. The demo site is that dashboard, built without a server, with
recordings made by `scripts/record-demo.py`.
