#!/usr/bin/env python3
"""Measures how many shipments ThermaRoute keeps up with.

Plays a day with more and more shipments at a fixed speed, and from 18:00 UTC, when most shipments are on their
way, measures for a minute of real time from the servers' metrics: readings stored per second, how far behind the consumers are, how long forecasts take, and
whether the simulation kept to the speed asked of it. Needs the full stack:  docker compose up -d --build

    python3 scripts/load-test.py                     # 250, 500 and 1,000 shipments
    python3 scripts/load-test.py --shipments 2000 --speed 120
"""

import argparse
import json
import re
import time
import urllib.request

SERVERS = ["http://localhost:8080", "http://localhost:8081"]


def call(base, method, path, body=None):
    request = urllib.request.Request(base + path, method=method, data=None if body is None else json.dumps(body).encode(),
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response) if "json" in response.headers.get("Content-Type", "") else response.read().decode()


def metrics():
    """Each metric over both servers, by full name with labels and by name alone."""
    totals = {}
    for base in SERVERS:
        try:
            text = call(base, "GET", "/actuator/prometheus")
        except OSError:
            continue
        for line in text.splitlines():
            if line.startswith("#"):
                continue
            match = re.match(r'^([a-z_]+)(\{[^}]*\})? ([0-9.eE+-]+|NaN)$', line)
            if match and match.group(3) != "NaN":
                name, labels, value = match.group(1), match.group(2) or "", float(match.group(3))
                # Counters add up across servers; percentiles, lag and CPU take the worst server. Both servers
                # share one machine here, so its CPU is the same for both.
                worst = "quantile" in labels or "lag" in name or name.startswith("system_cpu")
                for key in (name + labels, name):
                    totals[key] = max(totals.get(key, 0), value) if worst else totals.get(key, 0) + value
    return totals


def forecasts(m):
    return m.get("thermaroute_forecast_seconds_count", 0)


def stored(m):
    return m.get('thermaroute_readings_total{outcome="stored"}', 0)


def leader():
    for base in SERVERS:
        try:
            if call(base, "GET", "/api/status")["leader"]:
                return base
        except OSError:
            pass
    raise SystemExit("Neither server is leading. Is the stack up?")


def step(shipments, speed, seconds):
    base = leader()
    run = call(base, "POST", "/api/runs", {"scenario": "2024-07-19", "policy": "ACT", "speed": speed,
                                           "shipments": shipments, "seed": 7})
    # Measure in the evening rush, when most shipments are on their way, not in the quiet early morning.
    while call(base, "GET", f"/api/runs/{run['id']}")["simNow"] < run["simStart"][:11] + "18:00":
        time.sleep(2)
    start_run = call(base, "GET", f"/api/runs/{run['id']}")
    start = metrics()
    began = time.time()
    lags, forecast, cpu = [], [], []
    while time.time() - began < seconds:
        time.sleep(5)
        m = metrics()
        lags.append(m.get("kafka_consumer_fetch_manager_records_lag_max", 0))
        forecast.append(m.get('thermaroute_forecast_seconds{quantile="0.95"}', 0))
        cpu.append(m.get("system_cpu_usage", 0))
    end = metrics()
    end_run = call(base, "GET", f"/api/runs/{run['id']}")
    elapsed = time.time() - began
    simulated = (parse(end_run["simNow"]) - parse(start_run["simNow"])) / 60
    call(base, "POST", f"/api/runs/{run['id']}/stop")
    return {
        "shipments": shipments,
        "on the way": on_the_way(base, run["id"]),
        "readings per second": round((stored(end) - stored(start)) / elapsed),
        "forecasts per second": round((forecasts(end) - forecasts(start)) / elapsed),
        "simulated minutes per second": round(simulated / elapsed, 1),
        "asked for": round(speed / 60, 1),
        "most consumer lag": int(max(lags or [0])),
        "forecast p95, ms": round(1000 * max(forecast or [0])),
        "CPU busy": f"{round(100 * sum(cpu) / max(1, len(cpu)))}%",
    }


def on_the_way(base, run_id):
    return sum(1 for s in call(base, "GET", f"/api/runs/{run_id}/shipments") if s["status"] != "DELIVERED"
               and s["readings"] > 0)


def parse(iso):
    from datetime import datetime
    return datetime.fromisoformat(iso.replace("Z", "+00:00")).timestamp()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--shipments", type=int, action="append")
    parser.add_argument("--speed", type=float, default=300)
    parser.add_argument("--seconds", type=int, default=60)
    args = parser.parse_args()
    rows = [step(n, args.speed, args.seconds) for n in (args.shipments or [250, 500, 1000])]
    keys = list(rows[0])
    print("| " + " | ".join(keys) + " |")
    print("|" + "---:|" * len(keys))
    for row in rows:
        print("| " + " | ".join(f"{row[k]:,}" if isinstance(row[k], int) else str(row[k]) for k in keys) + " |")


if __name__ == "__main__":
    main()
