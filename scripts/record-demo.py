#!/usr/bin/env python3
"""Records the runs the demo site replays.

For each scenario, plays the same shipments twice, once with each policy, and saves each run's export to
frontend/public/demo/. Needs a running server (docker compose up -d --build) and nothing outside Python.

    python3 scripts/record-demo.py                       # every scenario, both policies
    python3 scripts/record-demo.py --scenario 2024-07-19 --speed 600
"""

import argparse
import json
import pathlib
import sys
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "frontend" / "public" / "demo"


def call(base, method, path, body=None, key=None):
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(base + path, data=data, method=method)
    request.add_header("Content-Type", "application/json")
    if key:
        request.add_header("X-Api-Key", key)
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.load(response)


def play(base, scenario, policy, args):
    run = call(base, "POST", "/api/runs", {"scenario": scenario, "policy": policy, "speed": args.speed,
                                           "shipments": args.shipments, "seed": args.seed}, args.key)
    print(f"  run {run['id']}: {policy} ", end="", flush=True)
    while True:
        time.sleep(5)
        run = call(base, "GET", f"/api/runs/{run['id']}")
        print(".", end="", flush=True)
        if run["status"] != "RUNNING":
            break
    # Give the consumers a moment to record the last messages.
    time.sleep(10)
    print(f" {run['status'].lower()}")
    export = call(base, "GET", f"/api/runs/{run['id']}/export")
    path = OUT / f"{scenario}-{policy.lower()}.json"
    path.write_text(json.dumps(export, separators=(",", ":")))
    print(f"  saved {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB)")
    return run["id"]


# What each product can travel in, as the dashboard offers it.
TREND_CONTAINERS = {
    "TABLETS": ["BLANKET"],
    "INSULIN": ["BOX_24", "BOX_48", "BOX_96", "ACTIVE", "BLANKET"],
    "VACCINE": ["BOX_24", "BOX_48", "BOX_96", "ACTIVE", "BLANKET"],
    "FROZEN_VACCINE": ["FROZEN_BOX"],
}
TREND_PRODUCTS = list(TREND_CONTAINERS)
TREND_HOURS = [6, 10, 15, 20]


def save_trends(base):
    """Departure risk for the choices the demo offers, written compactly: one row per airport and month."""
    print("trends ", end="", flush=True)
    airports, cells, context = None, {}, {}
    for product in TREND_PRODUCTS:
        for container in TREND_CONTAINERS[product]:
            for hour in TREND_HOURS:
                rows = call(base, "GET", f"/api/trends/departures?product={product}&container={container}&hour={hour}")
                airports = airports or sorted({r["airport"] for r in rows})
                rows.sort(key=lambda r: (r["airport"], r["month"]))
                cells[f"{product}|{container}|{hour}"] = [[r["chanceExcursion"], r["minutesOutMedian"]] for r in rows]
                context[str(hour)] = [[r["chanceLateHour"], r["airMean"]] for r in rows]
                print(".", end="", flush=True)
    (OUT / "trends.json").write_text(json.dumps({"airports": airports, "hours": TREND_HOURS, "cells": cells,
                                                 "context": context}, separators=(",", ":")))
    print(" saved")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--server", default="http://localhost:8080")
    parser.add_argument("--scenario", action="append", help="a day to record; give it more than once for several")
    parser.add_argument("--speed", type=float, default=300)
    parser.add_argument("--shipments", type=int, default=150)
    parser.add_argument("--seed", type=int, default=2024)
    parser.add_argument("--key", help="the API key, if the server has one")
    parser.add_argument("--skip-trends", action="store_true", help="don't save the departure risk trends")
    args = parser.parse_args()

    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "model.json").write_text(json.dumps(call(args.server, "GET", "/api/model")))
    (OUT / "airports.json").write_text(json.dumps(call(args.server, "GET", "/api/airports")))
    scenarios = call(args.server, "GET", "/api/scenarios")
    wanted = args.scenario or [s["id"] for s in scenarios]
    index = []
    for scenario in scenarios:
        if scenario["id"] not in wanted:
            continue
        print(scenario["id"], scenario["name"])
        ids = {policy: play(args.server, scenario["id"], policy, args) for policy in ("WATCH", "ACT")}
        summaries = {row["id"]: row for row in call(args.server, "GET", "/api/trends/runs")}
        index.append({"scenario": scenario, "watch": summaries[ids["WATCH"]], "act": summaries[ids["ACT"]],
                      "files": {"watch": f"{scenario['id']}-watch.json", "act": f"{scenario['id']}-act.json"}})
        # Saved after each day, so the dashboard can play the days already recorded.
        save_index(index, wanted)
    if not args.skip_trends:
        save_trends(args.server)


def save_index(index, wanted):
    """Writes the list of recorded days, keeping days recorded earlier that weren't recorded again."""
    existing = OUT / "index.json"
    if existing.exists():
        index = [e for e in json.loads(existing.read_text()) if e["scenario"]["id"] not in wanted] + index
    existing.write_text(json.dumps(sorted(index, key=lambda e: e["scenario"]["id"]), indent=2))
    print("  saved", existing.relative_to(ROOT))


if __name__ == "__main__":
    sys.exit(main())
