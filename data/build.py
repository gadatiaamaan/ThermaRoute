"""Step 2: turn the 2024 flights and weather into the files the server reads.

Reads   data/raw/flights_2024.parquet   (from extract.py)
        data/raw/weather/asos_<code>.csv   (hourly observations from the Iowa Environmental Mesonet)
        data/raw/airports.csv              (OurAirports)
Writes  server/src/main/resources/data/
          airports.json          names, coordinates, time zones, cool rooms
          delay-model.json       how late departures run, by airport, airline, month, and time of day
          model-evaluation.json  how well that model predicted flights it was not built from
          conditions.json        typical temperature, cloud, and thunderstorms by airport, month, and hour
          schedule-week.csv      a normal week of flights, for running on today's date
          scenarios/<id>/        the real flights and weather of each day that can be replayed

Every number in the output can be traced back to a query in this file.
"""

import csv
import json
import math
import pathlib
import sys

import duckdb

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from airports import AIRPORTS, CODES

HERE = pathlib.Path(__file__).parent
RAW = HERE / "raw"
OUT = HERE.parent / "server" / "src" / "main" / "resources" / "data"

# Points of the delay distribution that are stored. The tail is stored more finely because long delays are
# the ones that spoil medicine.
LEVELS = [round(0.05 * i, 2) for i in range(1, 20)] + [0.975, 0.99, 0.995]

# Hours of scheduled departure, in local time, grouped so each group has enough flights to measure.
BUCKETS = "CASE WHEN h < 6 THEN 0 WHEN h < 10 THEN 1 WHEN h < 14 THEN 2 WHEN h < 18 THEN 3 WHEN h < 21 THEN 4 ELSE 5 END"

# How an airport is running, from the share of recent departures that were cancelled or 30+ minutes late:
# below 10% is level 0, below 25% level 1, below 50% level 2, and anything worse level 3.
RUNNING_LIMITS = [0.10, 0.25, 0.50]
# With fewer recent departures than this, how the airport is running is treated as unknown.
MIN_EARLIER = 4

# A group needs this many flights before its own numbers are used. Smaller groups use the next broader one.
MIN_FLIGHTS = 300

SCENARIOS = [
    {
        "id": "2024-07-19",
        "name": "Heat wave and the global IT outage",
        "summary": "A faulty CrowdStrike update took down airline systems worldwide on the morning of July 19, 2024. "
                   "Thousands of flights were cancelled while Phoenix, Dallas, and Houston baked in the heat, and "
                   "delays carried on for days.",
    },
    {
        "id": "2024-01-16",
        "name": "Arctic blast",
        "summary": "Air from the Arctic pushed Chicago to -16 °F on January 16, 2024. Refrigerated medicine that must "
                   "stay above 2 °C can freeze within an hour on a ramp that cold, and storms had cancelled flights "
                   "across the Midwest.",
    },
    {
        "id": "2024-10-16",
        "name": "An ordinary day",
        "summary": "A mild Wednesday in October 2024 with no cancellations between these airports. It shows what "
                   "ThermaRoute looks like when there is little to worry about.",
    },
]


def cloud_function(db: duckdb.DuckDBPyConnection) -> None:
    # Share of the sky covered, from the METAR cloud codes.
    db.execute("""
        CREATE MACRO cover_of(code) AS CASE code
            WHEN 'FEW' THEN 0.2 WHEN 'SCT' THEN 0.45 WHEN 'BKN' THEN 0.75
            WHEN 'OVC' THEN 1.0 WHEN 'VV ' THEN 1.0 WHEN 'VV' THEN 1.0 ELSE 0.0 END
    """)


def airports() -> list[dict]:
    found = {}
    with open(RAW / "airports.csv", newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            if row["iata_code"] in AIRPORTS and row["type"] == "large_airport":
                found[row["iata_code"]] = row
    result = []
    for code in CODES:
        row = found[code]
        tz, cool_room = AIRPORTS[code]
        result.append({
            "code": code,
            "name": row["name"],
            "city": row["municipality"],
            "latitude": round(float(row["latitude_deg"]), 4),
            "longitude": round(float(row["longitude_deg"]), 4),
            "timeZone": tz,
            "coolRoom": cool_room,
        })
    return result


def delay_cells(db: duckdb.DuckDBPyConnection, where: str) -> dict:
    """The delay distribution of every group with enough flights, from the narrowest grouping to the broadest."""
    levels = "[" + ", ".join(str(p) for p in LEVELS) + "]"
    groupings = [
        ("origin, carrier, m, bucket", "origin || '|' || carrier || '|' || m || '|' || bucket"),
        ("origin, m, bucket", "origin || '|*|' || m || '|' || bucket"),
        ("origin, carrier, m", "origin || '|' || carrier || '|' || m || '|*'"),
        ("origin, m", "origin || '|*|' || m || '|*'"),
        ("origin", "origin || '|*|*|*'"),
        ("()", "'*|*|*|*'"),
    ]
    cells = {}
    for columns, key in groupings:
        rows = db.execute(f"""
            SELECT {key} AS k, count(*) AS n, avg(cancelled::INTEGER) AS cancel,
                   quantile_cont(late, {levels}) FILTER (WHERE NOT cancelled) AS q
            FROM flights WHERE {where}
            GROUP BY {columns} HAVING count(*) >= {MIN_FLIGHTS} OR {key} = '*|*|*|*'
        """).fetchall()
        for k, n, cancel, q in rows:
            cells[k] = {"n": n, "cancel": round(cancel, 5), "q": [round(v, 1) for v in q]}
    return cells


def same_day_cells(db: duckdb.DuckDBPyConnection, where: str) -> dict:
    """Delay distributions for when it is known how the airport is running and whether there are storms."""
    levels = "[" + ", ".join(str(p) for p in LEVELS) + "]"
    groupings = [
        ("origin, running, storm, bucket", "origin || '|' || running || '|' || storm || '|' || bucket"),
        ("origin, running, storm", "origin || '|' || running || '|' || storm || '|*'"),
        ("running, storm, bucket", "'*|' || running || '|' || storm || '|' || bucket"),
        ("running, storm", "'*|' || running || '|' || storm || '|*'"),
    ]
    cells = {}
    for columns, key in groupings:
        rows = db.execute(f"""
            SELECT {key} AS k, count(*) AS n, avg(cancelled::INTEGER) AS cancel,
                   quantile_cont(late, {levels}) FILTER (WHERE NOT cancelled) AS q
            FROM flights WHERE ({where}) AND running >= 0
            GROUP BY {columns} HAVING count(*) >= {MIN_FLIGHTS}
        """).fetchall()
        for k, n, cancel, q in rows:
            cells[k] = {"n": n, "cancel": round(cancel, 5), "q": [round(v, 1) for v in q]}
    return cells


def lookup_same_day(cells: dict, base: dict, origin: str, running: int, storm: int, bucket: int) -> dict:
    """Same search order as DelayModel.java. Falls back to the planning model when nothing is known."""
    if running < 0:
        return base
    for key in (f"{origin}|{running}|{storm}|{bucket}", f"{origin}|{running}|{storm}|*",
                f"*|{running}|{storm}|{bucket}", f"*|{running}|{storm}|*"):
        if key in cells:
            return cells[key]
    return base


def lookup(cells: dict, origin: str, carrier: str, month: int, bucket: int) -> dict:
    """Same search order as DelayModel.java: the narrowest group that has enough flights."""
    for key in (f"{origin}|{carrier}|{month}|{bucket}", f"{origin}|*|{month}|{bucket}",
                f"{origin}|{carrier}|{month}|*", f"{origin}|*|{month}|*", f"{origin}|*|*|*", "*|*|*|*"):
        if key in cells:
            return cells[key]
    raise KeyError(origin)


def chance_late(cell: dict, minutes: float) -> float:
    """Chance a departure is cancelled or leaves at least this late. Same arithmetic as DelayModel.java."""
    return cell["cancel"] + (1 - cell["cancel"]) * chance_at_least(cell["q"], minutes)


def chance_at_least(q: list[float], minutes: float) -> float:
    if minutes <= 0:
        return 1.0
    # Below the last stored point, read the share of flights from the stored points, in a straight line between them.
    below = 0.0
    for i, (level, value) in enumerate(zip(LEVELS, q)):
        if value >= minutes:
            if i == 0:
                below = level * minutes / value if value > 0 else 0.0
            else:
                lo_level, lo_value = LEVELS[i - 1], q[i - 1]
                below = lo_level + (level - lo_level) * (minutes - lo_value) / (value - lo_value) if value > lo_value else lo_level
            return 1 - below
    # Past the last point the chance keeps halving at the rate it halved between the last two points.
    scale = max((q[-1] - q[-2]) / math.log(2), 1.0)
    return (1 - LEVELS[-1]) * math.exp(-(minutes - q[-1]) / scale)


def evaluate(db: duckdb.DuckDBPyConnection) -> dict:
    """Builds the models without every fifth day of each month, then checks them on those days."""
    cells = delay_cells(db, "NOT held_out")
    same_day = same_day_cells(db, "NOT held_out")
    test = db.execute("""
        SELECT origin, carrier, m, bucket, running, storm, cancelled, late FROM flights WHERE held_out
    """).fetchall()
    result = {
        "heldOutFlights": len(test),
        "method": "Built from the other days of 2024, then tested on every fifth day of each month "
                  "(the 5th, 10th, 15th, 20th, 25th, and 30th), which the models never saw.",
        "knownHowAirportIsRunning": round(sum(1 for t in test if t[4] >= 0) / len(test), 4),
        "thresholds": [],
    }
    for minutes in (15, 60, 180):
        overall = sum(1 for t in test if t[6] or t[7] >= minutes) / len(test)
        totals = {"average": 0.0, "airport": 0.0, "planning": 0.0, "sameDay": 0.0}
        bins = {"planning": [[0, 0.0, 0] for _ in range(10)], "sameDay": [[0, 0.0, 0] for _ in range(10)]}
        for origin, carrier, month, bucket, running, storm, cancelled, late in test:
            happened = 1.0 if cancelled or late >= minutes else 0.0
            base = lookup(cells, origin, carrier, month, bucket)
            chances = {
                "average": overall,
                "airport": chance_late(cells[f"{origin}|*|*|*"], minutes),
                "planning": chance_late(base, minutes),
                "sameDay": chance_late(lookup_same_day(same_day, base, origin, running, storm, bucket), minutes),
            }
            for name, p in chances.items():
                totals[name] += (p - happened) ** 2
            for name in bins:
                b = bins[name][min(int(chances[name] * 10), 9)]
                b[0] += 1
                b[1] += chances[name]
                b[2] += happened
        n = len(test)
        brier = {name: total / n for name, total in totals.items()}
        result["thresholds"].append({
            "minutes": minutes,
            "actualShare": round(overall, 4),
            "brier": {name: round(value, 5) for name, value in brier.items()},
            "planningSkill": round(1 - brier["planning"] / brier["average"], 4),
            "sameDaySkill": round(1 - brier["sameDay"] / brier["average"], 4),
            "calibration": {
                name: [{"flights": count, "predicted": round(total_p / count, 4), "actual": round(hits / count, 4)}
                       for count, total_p, hits in rows if count >= 200]
                for name, rows in bins.items()
            },
        })
    # How often the delay fell at or below each model's 90th percentile. Close to 0.90 means the spread is honest.
    for name in ("planning", "sameDay"):
        covered = total = 0
        for origin, carrier, month, bucket, running, storm, cancelled, late in test:
            if not cancelled:
                base = lookup(cells, origin, carrier, month, bucket)
                cell = base if name == "planning" else lookup_same_day(same_day, base, origin, running, storm, bucket)
                covered += late <= cell["q"][LEVELS.index(0.9)]
                total += 1
        result[f"{name}ShareAtOrBelow90thPercentile"] = round(covered / total, 4)
    return result


def routes(db: duckdb.DuckDBPyConnection) -> dict:
    rows = db.execute("""
        SELECT origin || '-' || dest, count(*) / 366.0, median(sched_minutes),
               avg(arr_delay - dep_delay), stddev_samp(arr_delay - dep_delay), any_value(distance_miles)
        FROM flights WHERE NOT cancelled AND NOT diverted AND arr_delay IS NOT NULL
        GROUP BY origin, dest HAVING count(*) >= 100
    """).fetchall()
    return {
        r[0]: {"flightsPerDay": round(r[1], 1), "scheduledMinutes": round(r[2]), "gainedInAir": round(r[3], 1),
               "gainedInAirSpread": round(r[4], 1), "miles": r[5]}
        for r in rows
    }


def conditions(db: duckdb.DuckDBPyConnection) -> dict:
    rows = db.execute("""
        SELECT w.airport, month(timezone(z.tz, w.observed)) AS m, hour(timezone(z.tz, w.observed)) AS h,
               avg(temp_c), quantile_cont(temp_c, 0.9), quantile_cont(temp_c, 0.1), avg(cloud), avg(thunder::INTEGER)
        FROM weather w JOIN zones z ON z.code = w.airport
        WHERE year(w.observed) = 2024
        GROUP BY ALL ORDER BY ALL
    """).fetchall()
    result: dict = {}
    for airport, month, hour, mean, p90, p10, cloud, thunder in rows:
        result.setdefault(airport, {}).setdefault(str(month), []).append(
            [hour, round(mean, 1), round(p90, 1), round(p10, 1), round(cloud, 2), round(thunder, 3)])
    return result


def write_csv(path: pathlib.Path, header: list[str], rows) -> int:
    path.parent.mkdir(parents=True, exist_ok=True)
    count = 0
    with open(path, "w", newline="") as f:
        out = csv.writer(f, lineterminator="\n")
        out.writerow(header)
        for row in rows:
            out.writerow(["" if v is None else str(v).lower() if isinstance(v, bool) else v for v in row])
            count += 1
    return count


def iso(column: str) -> str:
    return f"strftime({column}, '%Y-%m-%dT%H:%M:%SZ')"


def scenario_files(db: duckdb.DuckDBPyConnection, scenario: dict) -> dict:
    day = scenario["id"]
    folder = OUT / "scenarios" / day
    # Shipments leave during the day itself, in US time, and can take until the next evening to arrive.
    flights = write_csv(folder / "flights.csv",
        ["carrier", "flight", "origin", "dest", "scheduledDeparture", "scheduledArrival", "departure", "arrival",
         "cancelled", "diverted"],
        db.execute(f"""
            SELECT carrier, flight_number, origin, dest, {iso('sched_dep')}, {iso('sched_arr')},
                   {iso('actual_dep')}, {iso('actual_arr')}, cancelled, diverted
            FROM flights
            WHERE sched_dep >= TIMESTAMPTZ '{day} 04:00:00+00' AND sched_dep < TIMESTAMPTZ '{day} 04:00:00+00' + INTERVAL 56 HOUR
            ORDER BY sched_dep, carrier, flight_number
        """).fetchall())
    weather = write_csv(folder / "weather.csv", ["airport", "observed", "temperature", "cloud", "thunder"],
        db.execute(f"""
            SELECT airport, {iso('observed')}, round(temp_c, 1), cloud, thunder FROM weather
            WHERE observed >= TIMESTAMPTZ '{day} 00:00:00+00' - INTERVAL 6 HOUR
              AND observed <  TIMESTAMPTZ '{day} 00:00:00+00' + INTERVAL 72 HOUR
            ORDER BY airport, observed
        """).fetchall())
    stats = db.execute(f"""
        SELECT count(*), avg(cancelled::INTEGER), avg(CASE WHEN late >= 60 THEN 1 ELSE 0 END)
        FROM flights WHERE flight_date = DATE '{day}'
    """).fetchone()
    return {**scenario, "flightsThatDay": stats[0], "cancelledShare": round(stats[1], 4),
            "hourLateShare": round(stats[2], 4), "flightRows": flights, "weatherRows": weather}


def main() -> None:
    db = duckdb.connect()
    db.execute("SET TimeZone = 'UTC'")
    cloud_function(db)
    load(db)
    OUT.mkdir(parents=True, exist_ok=True)

    (OUT / "airports.json").write_text(json.dumps(airports(), indent=2) + "\n")
    print("airports.json")

    evaluation = evaluate(db)
    (OUT / "model-evaluation.json").write_text(json.dumps(evaluation, indent=2) + "\n")
    for t in evaluation["thresholds"]:
        print(f"  {t['minutes']:>3}+ min late or cancelled: actual {t['actualShare']:.1%}, "
              f"planning skill {t['planningSkill']:.1%}, same-day skill {t['sameDaySkill']:.1%}")
    print(f"  at or below the 90th percentile: planning {evaluation['planningShareAtOrBelow90thPercentile']:.1%}, "
          f"same day {evaluation['sameDayShareAtOrBelow90thPercentile']:.1%}")

    model = {
        "builtFrom": "US Bureau of Transportation Statistics, On-Time Performance, January to December 2024",
        "flights": db.execute("SELECT count(*) FROM flights").fetchone()[0],
        "levels": LEVELS,
        "minimumFlights": MIN_FLIGHTS,
        "hourGroups": [[0, 6], [6, 10], [10, 14], [14, 18], [18, 21], [21, 24]],
        "runningLimits": RUNNING_LIMITS,
        "minimumEarlierDepartures": MIN_EARLIER,
        "cells": delay_cells(db, "true"),
        "sameDay": same_day_cells(db, "true"),
        "routes": routes(db),
    }
    (OUT / "delay-model.json").write_text(json.dumps(model, separators=(",", ":")) + "\n")
    print(f"delay-model.json: {len(model['cells']):,} planning groups, {len(model['sameDay']):,} same-day groups, "
          f"{len(model['routes'])} routes")

    (OUT / "conditions.json").write_text(json.dumps(conditions(db), separators=(",", ":")) + "\n")
    print("conditions.json")

    # A normal week: Monday 7 October to Sunday 13 October 2024, scheduled times only.
    rows = write_csv(OUT / "schedule-week.csv",
        ["weekday", "carrier", "flight", "origin", "dest", "localDeparture", "scheduledMinutes"],
        db.execute("""
            SELECT isodow(flight_date), carrier, flight_number, f.origin, dest,
                   strftime(timezone(z.tz, sched_dep), '%H:%M'), sched_minutes
            FROM flights f JOIN zones z ON z.code = f.origin
            WHERE flight_date BETWEEN DATE '2024-10-07' AND DATE '2024-10-13'
            ORDER BY 1, 6, 2, 3
        """).fetchall())
    print(f"schedule-week.csv: {rows:,} flights")

    index = [scenario_files(db, s) for s in SCENARIOS]
    (OUT / "scenarios" / "index.json").write_text(json.dumps(index, indent=2) + "\n")
    for s in index:
        print(f"scenario {s['id']}: {s['flightRows']:,} flights, {s['weatherRows']:,} weather reports, "
              f"{s['cancelledShare']:.1%} cancelled")


def load(db: duckdb.DuckDBPyConnection) -> None:
    """Loads the flights and weather into tables, with local hour, month, and hour group worked out."""
    db.execute("CREATE TABLE zones (code VARCHAR, tz VARCHAR)")
    db.executemany("INSERT INTO zones VALUES (?, ?)", [(c, AIRPORTS[c][0]) for c in CODES])
    db.execute(f"""
        CREATE TABLE flights AS
        SELECT f.*, hour(timezone(z.tz, f.sched_dep)) AS h, month(timezone(z.tz, f.sched_dep)) AS m,
               greatest(coalesce(f.dep_delay, 0), 0) AS late,
               day(f.flight_date) % 5 = 0 AS held_out,
               {BUCKETS.replace('h ', 'hour(timezone(z.tz, f.sched_dep)) ')} AS bucket
        FROM '{RAW / "flights_2024.parquet"}' f JOIN zones z ON z.code = f.origin
    """)
    db.execute(f"""
        CREATE TABLE weather AS
        SELECT station AS airport,
               timezone('UTC', strptime(valid, '%Y-%m-%d %H:%M')) AS observed,
               (TRY_CAST(tmpf AS DOUBLE) - 32) * 5 / 9 AS temp_c,
               greatest(cover_of(skyc1), cover_of(skyc2)) AS cloud,
               coalesce(wxcodes, '') LIKE '%TS%' AS thunder
        FROM read_csv('{RAW / "weather" / "asos_*.csv"}', header = true, all_varchar = true)
        WHERE TRY_CAST(tmpf AS DOUBLE) IS NOT NULL
    """)
    same_day_features(db)


def same_day_features(db: duckdb.DuckDBPyConnection) -> None:
    """What could be known about each departure an hour before it was due to leave.

    How the airport is running: of the departures due 90 minutes to 3 hours earlier, the share that was cancelled
    or left 30 or more minutes late. A flight due 90 minutes earlier has either left or is at least 30 minutes
    late by then, so this uses nothing that wasn't known yet.
    Storms: whether a thunderstorm was reported at the airport in the two hours before that point.
    """
    db.execute("ALTER TABLE flights ADD COLUMN id BIGINT")
    db.execute("UPDATE flights SET id = rowid")
    db.execute("""
        CREATE TABLE running AS
        SELECT f.id, count(*) AS earlier, avg((p.cancelled OR p.late >= 30)::INTEGER) AS bad_share
        FROM flights f JOIN flights p
          ON p.origin = f.origin
         AND p.sched_dep >= f.sched_dep - INTERVAL 3 HOUR
         AND p.sched_dep <  f.sched_dep - INTERVAL 90 MINUTE
        GROUP BY f.id
    """)
    db.execute("""
        CREATE TABLE storms AS
        SELECT f.id, bool_or(w.thunder) AS storm
        FROM flights f JOIN weather w
          ON w.airport = f.origin
         AND w.observed >= f.sched_dep - INTERVAL 3 HOUR
         AND w.observed <  f.sched_dep - INTERVAL 1 HOUR
        GROUP BY f.id
    """)
    db.execute(f"""
        CREATE OR REPLACE TABLE flights AS
        SELECT f.*,
               CASE WHEN coalesce(r.earlier, 0) < {MIN_EARLIER} THEN -1
                    {" ".join(f"WHEN r.bad_share < {limit} THEN {level}" for level, limit in enumerate(RUNNING_LIMITS))}
                    ELSE {len(RUNNING_LIMITS)} END AS running,
               coalesce(s.storm, false)::INTEGER AS storm
        FROM flights f LEFT JOIN running r ON r.id = f.id LEFT JOIN storms s ON s.id = f.id
    """)


if __name__ == "__main__":
    main()
