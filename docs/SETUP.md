# Setup

Everything here is free and open source.

## Run it on your computer

You need [Docker](https://www.docker.com/products/docker-desktop/) with at least 4 GB of memory.

```bash
docker compose up -d --build
```

The first build takes a few minutes. Then start a run, and open http://localhost:8080/?live to follow it:

```bash
curl -X POST localhost:8080/api/runs -H 'Content-Type: application/json' \
  -d '{"scenario": "2024-07-19", "policy": "ACT", "speed": 300}'
```

| Choice | What it does |
|---|---|
| `scenario` | `2024-01-16` (the arctic blast), `2024-07-19` (the heat wave and the CrowdStrike outage), `2024-10-16` (an ordinary day), or `live` for today, with live weather and airport status |
| `policy` | `WATCH` to warn only, or `ACT` to also apply the fixes ThermaRoute recommends |
| `speed` | Simulated seconds for each real second. At 300, a day plays in about ten minutes. |
| `shipments` | How many, up to 1,000. 150 if left out. |
| `seed` | Which shipments are drawn. The same seed gives the same shipments. |

[API](API.md) lists everything else the server can do.

| Address | What's there |
|---|---|
| http://localhost:8080 | The dashboard and API, from the first server |
| http://localhost:8081 | The same, from the second server |
| http://localhost:3000 | Grafana, with the monitoring option below |
| http://localhost:9090 | Prometheus, with the monitoring option below |

To include Prometheus and Grafana, which can use up to 640 MB more memory:

```bash
docker compose --profile monitoring up -d --build
```

To stop, use `docker compose --profile monitoring down`. Add `-v` to delete all data.

Keep the computer awake during long runs. A laptop that sleeps pauses Docker, and Kafka can take a restart to
recover: `docker compose restart kafka`.

## Have Gemini write the reports

Without a key, deviation reports are written from a template, and say everything that matters. To have Gemini
write them instead, get a free key from [Google AI Studio](https://aistudio.google.com/apikey), then:

```bash
GEMINI_API_KEY=your-key docker compose up -d
```

Every report Gemini writes is checked against the facts before it is used, and the template takes over if it
fails.

## Publish the demo on Netlify

The demo is a static site, so it fits Netlify's free plan.

1. On [app.netlify.com](https://app.netlify.com), choose **Add new project**, then **Import an existing project**.
2. Choose GitHub and pick this repository.
3. Leave the build settings alone. [`netlify.toml`](../netlify.toml) already has them.
4. Choose **Deploy**.

To change the address, open **Project configuration** and choose **Change project name**.

To try the demo on your computer first:

```bash
cd frontend
npm ci
VITE_DEMO=true npm run dev
```

## Record the demo again

The demo plays runs recorded from the full system, in `frontend/public/demo`. To record them again, with the stack
running:

```bash
python3 scripts/record-demo.py                          # every day, warning only and acting: about an hour
python3 scripts/record-demo.py --scenario 2024-07-19    # one day
python3 scripts/results-table.py                        # the results table, from what was recorded
```

## Rebuild the data

The flights, weather and delay models in `server/src/main/resources/data` are built from public records by the
pipeline in `data/`. [Data](../data/README.md) says where to download them and how to run it.

## Work on the code

Start TimescaleDB and Kafka, then run the server and dashboard outside Docker:

```bash
docker compose up -d timescale kafka
cd server && ./mvnw spring-boot:run        # http://localhost:8080
cd frontend && npm ci && npm run dev       # http://localhost:5173, in a second terminal
```

You need Java 21 and Node 22. The dashboard passes API calls on to the server.

## Settings

Set these as environment variables on the server.

| Setting | Default | What it does |
|---|---|---|
| `THERMAROUTE_API_KEY` | none | Once set, every change through the API needs it, in an `X-Api-Key` header. **Always set it if others can reach the server.** |
| `GEMINI_API_KEY` | none | Has Gemini write deviation reports |
| `GEMINI_MODEL` | `gemini-2.5-flash` | The Gemini model to use |
| `THERMAROUTE_SPEED` | `120` | Speed of a new run that doesn't give one |
| `THERMAROUTE_SHIPMENTS` | `150` | Shipments in a new run that doesn't say |
| `THERMAROUTE_FORECAST_EVERY` | `15m` | How often each shipment gets a new forecast, in simulated time |
| `THERMAROUTE_SAMPLES` | `300` | Trips each forecast plays out |
| `THERMAROUTE_TICK` | `250ms` | How often the simulation steps, in real time |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | local TimescaleDB | Database connection |
| `KAFKA_SERVERS` | `localhost:9094` | Kafka connection |
| `PORT` | `8080` | The server's port |

## Use it for real

ThermaRoute is a demonstration: its world is simulated. To watch real shipments, it would need real tracker feeds
and airline messages in place of the simulator, sent to the same Kafka topics in the same form. Before any server
is reachable by others:

1. Set `THERMAROUTE_API_KEY` to a long random value, such as the output of `openssl rand -hex 32`.
2. Change the database password, and set up backups.
3. Put it behind HTTPS, and keep `/actuator` private.
