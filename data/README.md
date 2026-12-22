# Data

Everything ThermaRoute knows about flights and weather comes from public records of 2024. The raw files are not in
the repository; the files built from them are, in `server/src/main/resources/data/` (3.3 MB).

## Sources

| What | From | Terms |
|---|---|---|
| Every flight's scheduled and actual times, delays, cancellations and diversions | Bureau of Transportation Statistics, [On-Time Performance](https://www.transtats.bts.gov/Fields.asp?gnoyr_VQ=FGJ) | US government work, public domain |
| Hourly weather at each airport: temperature, cloud, and present weather | [Iowa Environmental Mesonet](https://mesonet.agron.iastate.edu/request/download.phtml), ASOS archive | Free to use with credit |
| Airport names, coordinates and time zones | [OurAirports](https://ourairports.com/data/) | Public domain |
| Live weather reports (METAR) and forecasts (TAF) | [aviationweather.gov](https://aviationweather.gov/data/api/) | US government work |
| Live airport status: ground stops and ground delay programs | [FAA NAS Status](https://nasstatus.faa.gov/) | US government work |
| US state outlines for the map | [us-atlas](https://github.com/topojson/us-atlas), from the Census Bureau | ISC license |

The 17 airports were picked for being large cargo stations spread across the country's climates: ATL, BOS, CLT,
DEN, DFW, EWR, IAH, IND, JFK, LAX, MIA, ORD, PHL, PHX, RDU, SFO and SEA. Twelve have a cargo handler with a
temperature-controlled cool room in the simulation; CLT, DEN, PHX, RDU and SEA do not, which is illustrative.

## Rebuilding

```bash
bash data/download.sh          # about 400 MB into data/raw/
python3 -m venv .venv && .venv/bin/pip install 'duckdb==1.*'
.venv/bin/python data/extract.py   # keeps 2024 flights between the 17 airports, times in UTC
.venv/bin/python data/build.py     # writes server/src/main/resources/data/, about two minutes
```

`extract.py` keeps the 1,012,715 flights of 2024 between the 17 airports. The data gives scheduled times as local
hhmm with no date for the arrival, so the scheduled arrival is worked out as the scheduled departure plus the
scheduled flight length, and the actual times as the scheduled ones plus the reported delays. Every time is
converted to UTC with each airport's time zone.

`build.py` turns those flights and the weather into:

| File | What it holds |
|---|---|
| `airports.json` | Names, coordinates, time zones, whether there is a cool room |
| `delay-model.json` | Delay distributions for the planning and same-day models, and each route's usual flight time |
| `model-evaluation.json` | How well those models did on held-out days, with calibration tables |
| `conditions.json` | Usual temperature, its spread, cloud, and chance of thunder, by airport, month and hour |
| `schedule-week.csv` | The flights of 7 to 13 October 2024, a normal week, used to run on today's date |
| `scenarios/<day>/` | The real flights and weather of each day that can be replayed |

Every number in the output comes from a query in `build.py`. [docs/MODELS.md](../docs/MODELS.md) describes the
models and how well they do.

## The replayed days

| Day | What happened | Flights between the 17 airports | Cancelled |
|---|---|---:|---:|
| 19 July 2024 | CrowdStrike's faulty update grounded airlines, in a heat wave | 3,024 | 19.1% |
| 16 January 2024 | An Arctic blast; Chicago fell to −16 °F | 2,323 | 11.0% |
| 16 October 2024 | A calm day, for comparison | 2,841 | 0.0% |

A simulated day starts at 04:00 UTC, which is night across the country.
