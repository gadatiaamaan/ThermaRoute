#!/usr/bin/env python3
"""Prints the results table in docs/RESULTS.md and the README, from the runs recorded by record-demo.py.

    python3 scripts/results-table.py
"""

import json
from pathlib import Path

INDEX = Path(__file__).resolve().parent.parent / "frontend" / "public" / "demo" / "index.json"


def hours(minutes):
    return f"{minutes / 60:,.0f} h"


def money(usd):
    return f"${usd / 1e6:.2f}M" if usd else "$0"


def main():
    days = json.loads(INDEX.read_text())
    print("| Day | ThermaRoute | Ruined | Value lost | Out of range at all | Time out of range | Fixes applied |")
    print("|---|---|---:|---:|---:|---:|---:|")
    for day in days:
        name = day["scenario"]["name"]
        for key, label in (("watch", "Warns only"), ("act", "Warns and acts")):
            run = day[key]
            print(f"| {name if key == 'watch' else ''} | {label} | {run['ruined']} | {money(run['valueLostUsd'])} "
                  f"| {run['withExcursion']} of {run['shipments']} | {hours(run['minutesOut'])} | {run['fixesApplied']} |")
    watch = sum(d["watch"]["ruined"] for d in days)
    act = sum(d["act"]["ruined"] for d in days)
    saved = sum(d["watch"]["valueLostUsd"] - d["act"]["valueLostUsd"] for d in days)
    print()
    across = "On this day" if len(days) == 1 else f"Across the {len(days)} days"
    print(f"{across}: {watch} shipments ruined when ThermaRoute only warns, {act} when it acts, "
          f"and {money(saved)} of medicine not lost.")


if __name__ == "__main__":
    main()
