# ThermaRoute

[![CI](https://github.com/gadatiaamaan/ThermaRoute/actions/workflows/ci.yml/badge.svg)](https://github.com/gadatiaamaan/ThermaRoute/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)
![Kafka Streams 3.9](https://img.shields.io/badge/Kafka%20Streams-3.9-231F20)
![TimescaleDB](https://img.shields.io/badge/TimescaleDB-2.32-FDB515)
![React 19](https://img.shields.io/badge/React-19-61DAFB)

**Medicine shipped by air, kept in range: ThermaRoute sees a ruined shipment coming, and works out what would save it.**

Insulin, vaccines and many other medicines must stay within a temperature range from the factory to the pharmacy.
On an airport ramp in July, or in a January wind, a shipment can leave its range within an hour, and a delayed or
cancelled flight leaves it waiting where nobody planned. ThermaRoute watches every shipment's tracker as the
readings arrive, forecasts each one's chance of being ruined before delivery from flight delays and the weather,
and when that chance is high, finds the fix: a cool-room hold or another flight. It alerts the people who can act,
keeps a tamper-evident record of everything, and writes the deviation report.

**[Try the demo](https://thermaroute.netlify.app)**: three real days of 2024, recorded, replayed in your browser.

![The operations view on 19 July 2024: 89 shipments on the way, six open alerts, and a map of where each one is](docs/images/operations.png)

| | |
|---|---|
| **The short version** | [Overview](docs/OVERVIEW.md): what it does and how it's built, in two minutes |
| **How it's designed** | [Architecture](docs/ARCHITECTURE.md): two sides that never share state, the flow of a reading, the audit trail, failover |
| **How it decides** | [Models](docs/MODELS.md): delay forecasts tested on 196,578 held-out flights, the heat model, the risk forecast |
| **What it achieves** | [Results](docs/RESULTS.md): three days with and without it acting, crash tests, a load test |
| **Where the numbers come from** | [Data](data/README.md): public 2024 flight and weather records, and how to rebuild everything |
| **Use it** | [Setup](docs/SETUP.md) and [API](docs/API.md) |
| **Why it's built this way** | [Plan](docs/PLAN.md): the problem, the promises, and what was left out |

## Highlights

- **Real days, replayed.** Every flight between 17 US airports on three days of 2024, with its real delays and
  cancellations, and each airport's hourly weather. A simulator moves 150 shipments through them minute by minute,
  and ThermaRoute only learns what a real system would: tracker readings, some late or repeated, and airline
  messages.
- **Forecasts that don't cheat.** Delay models built from a million 2024 flights and tested on days they never
  saw. A forecast plays out the rest of a trip 300 times, never knowing how a flight turned out before it happens.
- **Fixes compared fairly.** Keeping the plan, holding in a cool room and rebooking are forecast on the same random
  draws, and a fix is recommended only if it clearly helps.
- **Nothing lost, nothing counted twice.** Kafka Streams with exactly-once processing spots excursions; readings
  are stored once each, failed batches are retried, never dropped, and no decision is saved until Kafka has its
  record. Kill the leading server mid-run and the other takes over within two seconds; kill Kafka and everything
  picks up where it stopped.
- **A record that shows tampering.** Every event goes into a hash-chained audit trail that can be verified at any
  time, and each deviation report quotes its latest hash.
- **Reports that stick to the facts.** Written by a template, or by Gemini with a free key; every number, time,
  flight and airport in a model's report is checked against the facts before it is used.
- **Escalation like a real operation.** Alerts go to the station agent, then the duty manager, then quality
  assurance if nobody acknowledges them in time.

## Results

Each day was played twice with the same 150 shipments: once with ThermaRoute only warning, once with it also
applying the fix it recommends.

| Day | ThermaRoute | Ruined | Value lost | Out of range at all | Time out of range | Fixes applied |
|---|---|---:|---:|---:|---:|---:|
| Arctic blast | Warns only | 13 | $6.19M | 41 of 150 | 307 h | 0 |
|  | Warns and acts | 1 | $0.18M | 41 of 150 | 268 h | 28 |
| Heat wave and the global IT outage | Warns only | 2 | $1.68M | 28 of 150 | 80 h | 0 |
|  | Warns and acts | 0 | $0 | 26 of 150 | 67 h | 7 |
| An ordinary day | Warns only | 1 | $0.19M | 36 of 150 | 117 h | 0 |
|  | Warns and acts | 0 | $0 | 36 of 150 | 118 h | 1 |

Across the 3 days: 16 shipments ruined when ThermaRoute only warns, 1 when it acts, and $7.88M of medicine not lost.

Every shipment lost was tablets under a thermal blanket, chilled in the January cold or overheated in the afternoon sun;
no insulated box left its range. Killing the leading server mid-run, or Kafka for 30 seconds, lost nothing and
stored nothing twice. [Results](docs/RESULTS.md) has the stories behind each day, the crash and load tests, and how
to repeat them.

## Quick start

You need [Docker](https://www.docker.com/products/docker-desktop/) with at least 4 GB of memory.

```bash
git clone https://github.com/gadatiaamaan/ThermaRoute.git
cd ThermaRoute
docker compose up -d --build
```

Start a run from the API, then open http://localhost:8080/?live to follow it:

```bash
curl -X POST localhost:8080/api/runs -H 'Content-Type: application/json' \
  -d '{"scenario": "2024-07-19", "policy": "WATCH", "speed": 300}'
```

At speed 300 (five simulated minutes a second), a day and its overnight deliveries play in about ten minutes.
Click any shipment to see its temperatures, forecasts and audit trail, ask what could be done, acknowledge alerts,
and write its deviation report. `"scenario": "live"` runs on
today's date, with live weather from aviationweather.gov and airport status from the FAA.

To have Gemini write reports, set `GEMINI_API_KEY` (free from Google AI Studio) before `docker compose up`. Add
`--profile monitoring` for Prometheus and a Grafana board at http://localhost:3000. Stop everything with
`docker compose down`, or add `-v` to delete its data too.

## How it works

```mermaid
flowchart LR
    subgraph World[The world, simulated]
        Sim[Simulator: flights, weather,<br/>handling, container heat]
    end
    Sim -->|tracker readings| R[(Kafka<br/>readings)]
    Sim -->|airline messages| E[(Kafka<br/>events)]
    R --> D[Excursion detector<br/>Kafka Streams]
    D --> E
    R --> W[Reading writer]
    E --> A[Event recorder:<br/>audit trail, alerts]
    W --> DB[(TimescaleDB)]
    A --> DB
    DB --> F[Forecasts and options]
    F -->|risk changes| E
    F -->|holds and rebookings| C[Commands] --> Sim
    DB --> UI[Dashboard and API]
```

The simulator is the world, and keeps its truth to itself. ThermaRoute builds its picture only from Kafka
messages, and its decisions reach the world the way a real system's would: as commands to the handlers. One
server, chosen with a database lock, runs the simulation and forecasts; every server shares the work of reading
Kafka. [Architecture](docs/ARCHITECTURE.md) has the details.

## Testing

```bash
cd server && ./mvnw verify        # unit tests, then whole days end to end with TimescaleDB and Kafka in Docker
cd frontend && npm test           # the replay engine
python3 scripts/crash-test.py     # kills the leading server mid-run (or Kafka, with --kill kafka) and checks nothing was lost
python3 scripts/load-test.py      # how many shipments it keeps up with
```

## Project layout

| Folder | What's in it |
|---|---|
| `server/` | The Spring Boot service: simulation, excursion detector, forecasts, alerts, audit, reports, API |
| `frontend/` | The React dashboard, which also plays recorded runs for the demo site |
| `data/` | The Python and DuckDB pipeline that builds the delay models and replay days from public data |
| `scripts/` | Recording the demo, the crash test and the load test |
| `monitoring/` | Prometheus and the Grafana board |
| `docs/` | Architecture, models, results and API |

## What is real and what isn't

The flights, delays, cancellations and weather are real 2024 records. The shipments, shippers, values and product
limits are made up, and the heat model is a simplified one, tuned to behave like real containers rather than
measured from them. The point is the system: how it learns from imperfect data, forecasts, decides, and keeps a
record that holds up.

## License

[MIT](LICENSE)
