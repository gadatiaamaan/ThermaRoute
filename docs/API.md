# API

All responses are JSON, and times are ISO 8601 in UTC. If the server has an API key (`THERMAROUTE_API_KEY`),
anything that changes state needs it in an `X-Api-Key` header; reading never does. Errors come as
`{"error": "..."}` with 400 for a bad request, 401 for a missing key, 404 for something that doesn't exist, 409
for something that can't be done now, and 503 when Kafka or the database can't be reached. A 503 changes nothing,
so the request can simply be tried again.

## Runs

| Method | Path | What it does |
|---|---|---|
| `GET` | `/api/runs` | Every run, newest first |
| `GET` | `/api/runs/current` | The run being played, or else the last one |
| `GET` | `/api/runs/{id}` | One run |
| `POST` | `/api/runs` | Starts a run, stopping any other |
| `POST` | `/api/runs/{id}/pause`, `/resume`, `/stop` | Pauses, resumes or stops it |
| `PUT` | `/api/runs/{id}/speed` | `{"speed": 300}`: simulated seconds per real second |
| `GET` | `/api/runs/{id}/shipments` | Its shipments, as ThermaRoute knows them |
| `GET` | `/api/runs/{id}/alerts?open=true` | Its alerts, most severe first |
| `GET` | `/api/runs/{id}/export?every=15` | Everything about it in one document, for replay |

Starting a run:

```bash
curl -X POST localhost:8080/api/runs -H 'Content-Type: application/json' \
  -d '{"scenario": "2024-07-19", "policy": "ACT", "speed": 300, "shipments": 150, "seed": 2024}'
```

Every field is optional. `scenario` is a day from `/api/scenarios`, or `live` for today, with live weather and
airport status. `policy` is `WATCH` (ThermaRoute warns, people decide) or `ACT` (it also applies its recommended
fix). The same seed always makes the same shipments.

## Shipments

| Method | Path | What it does |
|---|---|---|
| `GET` | `/api/shipments/{id}` | The shipment, its flights, alerts and the changes asked for |
| `GET` | `/api/shipments/{id}/readings?every=15` | Its tracker readings, one every so many minutes |
| `GET` | `/api/shipments/{id}/forecasts` | Every forecast made for it |
| `GET` | `/api/shipments/{id}/options` | What could be done now, each forecast the same way |
| `POST` | `/api/shipments/{id}/options/{optionId}/apply` | `{"by": "J. Ortiz"}`: does it |
| `GET` | `/api/shipments/{id}/audit` | Its audit trail |
| `GET` | `/api/shipments/{id}/audit/verify` | Checks every hash in the trail |
| `POST` | `/api/shipments/{id}/report` | Writes its deviation report |
| `GET` | `/api/shipments/{id}/report` | The last report written |

An option, as `/options` returns it:

```json
{
  "id": "hold",
  "kind": "HOLD",
  "title": "Hold in cool rooms",
  "explanation": "Keep the flights, but wait inside at DFW until 35 minutes before each flight leaves, ...",
  "flights": [],
  "holds": ["DFW"],
  "forecast": {
    "madeAt": "2024-07-19T19:15:00Z", "samples": 300, "firstExcursion": "2024-07-19T21:40:00Z",
    "chanceRuined": 0.04, "chanceExcursion": 0.31, "minutesOutMedian": 0, "minutesOutHigh": 45,
    "arrivalMedian": "2024-07-19T23:50:00Z", "arrivalLate": "2024-07-20T01:10:00Z", "level": "OK",
    "causes": [{"airport": "DFW", "place": "RAMP", "share": 0.8}]
  },
  "recommended": true
}
```

An option's id stays the same while the situation lasts, so it can be applied after it is shown. Applying writes a
command for the handlers, records who chose it in the audit trail, and has the shipment forecast again as soon as
the change is in place.

## Alerts

| Method | Path | What it does |
|---|---|---|
| `POST` | `/api/alerts/{id}/acknowledge` | `{"by": "J. Ortiz", "note": "Moved to the cool room"}` |

## Reference and trends

| Method | Path | What it does |
|---|---|---|
| `GET` | `/api/scenarios` | The days that can be replayed |
| `GET` | `/api/airports`, `/api/products`, `/api/containers` | What the simulation covers |
| `GET` | `/api/model` | How well the delay models did on held-out days |
| `GET` | `/api/trends/departures?product=INSULIN&container=BOX_48&hour=15` | Departure risk by airport and month |
| `GET` | `/api/trends/departures/{airport}?product=...&container=...` | One airport by month and hour |
| `GET` | `/api/trends/runs` | What happened in every run: ruined, value lost, time out of range |
| `GET` | `/api/trends/excursions` | Where and when excursions started, across runs |
| `GET` | `/api/status` | Whether this server is the leader, and the excursion detector's state |

## Operations

| Path | What it is |
|---|---|
| `/actuator/health` | Up or down, with the database |
| `/actuator/prometheus` | Metrics: readings stored and repeated, events by kind, alerts opened, forecast time, simulated time, and the usual JVM, Kafka and database ones |
