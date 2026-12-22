#!/usr/bin/env python3
"""Kills the server that is running the simulation, or Kafka, mid-run, and checks that nothing was lost.

Needs the full stack:  docker compose up -d --build

  1. Starts a run, and waits for the evening rush, with readings being stored steadily.
  2. Finds the leader, and kills its container without warning (docker kill, like a crash or a lost machine).
     With --kill kafka, kills Kafka instead and starts it again 30 seconds later.
  3. Waits for the other server to take over, or for Kafka to come back, and for the run to finish.
  4. Checks, from the database: every shipment's audit trail verifies, no reading was stored twice, every
     shipment's readings have no gaps the excursion detector didn't report, and every shipment the simulation
     delivered is recorded by ThermaRoute as delivered, so none of its events went missing.

    python3 scripts/crash-test.py
    python3 scripts/crash-test.py --kill kafka
"""

import argparse
import json
import subprocess
import sys
import time
import urllib.request

KAFKA_DOWN = 30
SERVERS = {"server-1": "http://localhost:8080", "server-2": "http://localhost:8081"}


def get(base, path):
    with urllib.request.urlopen(base + path, timeout=30) as response:
        return json.load(response)


def post(base, path, body):
    request = urllib.request.Request(base + path, data=json.dumps(body).encode(), method="POST",
                                     headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def sql(query):
    out = subprocess.run(["docker", "compose", "exec", "-T", "timescale", "psql", "-U", "thermaroute", "-tAc", query],
                         capture_output=True, text=True, check=True)
    return out.stdout.strip()


def undelivered(run_id):
    """Shipments the simulation delivered that ThermaRoute hasn't recorded as delivered."""
    return sql(f"""select count(*) from shipments s join world_state w on w.shipment_id = s.id
                   where s.run_id = {run_id} and s.status <> 'DELIVERED' and (w.state->>'delivered')::boolean""")


def leader():
    for name, base in SERVERS.items():
        try:
            if get(base, "/api/status")["leader"]:
                return name, base
        except OSError:
            pass
    return None, None


def running(base, run_id):
    try:
        return get(base, f"/api/runs/{run_id}")["status"] == "RUNNING"
    except OSError:
        return True


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--kill", choices=["leader", "kafka"], default="leader",
                        help="the leading server (the default), or Kafka itself")
    args = parser.parse_args()
    name, base = None, None
    for _ in range(30):
        name, base = leader()
        if name:
            break
        time.sleep(2)
    if not name:
        sys.exit("Neither server is leading. Is the stack up?")
    run = post(base, "/api/runs", {"scenario": "2024-07-19", "policy": "ACT", "speed": 600, "shipments": 100,
                                   "seed": 99})
    print(f"run {run['id']} started on {name}")
    # Kill it in the evening rush, once readings are being stored steadily.
    stored = f"select count(*) from readings r join shipments s on s.id = r.shipment_id where s.run_id = {run['id']}"
    while True:
        now = get(base, f"/api/runs/{run['id']}")["simNow"]
        before = int(sql(stored))
        if now >= run["simStart"][:11] + "18:00" and before >= 1000:
            break
        time.sleep(2)
    if args.kill == "kafka":
        print(f"at {now[11:16]} simulated, with {before:,} readings stored: killing Kafka for {KAFKA_DOWN} s")
        subprocess.run(["docker", "compose", "kill", "kafka"], check=True, capture_output=True)
        time.sleep(KAFKA_DOWN)
        subprocess.run(["docker", "compose", "start", "kafka"], check=True, capture_output=True)
        print("Kafka is back")
        other = name
    else:
        print(f"at {now[11:16]} simulated, with {before:,} readings stored: killing {name}")
        subprocess.run(["docker", "compose", "kill", name], check=True, capture_output=True)
        killed = time.time()
        other = next(n for n in SERVERS if n != name)
        while True:
            try:
                if get(SERVERS[other], "/api/status")["leader"]:
                    break
            except OSError:
                pass
            time.sleep(0.5)
        print(f"{other} took over after {time.time() - killed:.1f} s")
        subprocess.run(["docker", "compose", "start", name], check=True, capture_output=True)

    while running(SERVERS[other], run["id"]):
        time.sleep(3)
    # The simulation has finished; give ThermaRoute up to three minutes to record the last messages.
    finished = time.time()
    while time.time() - finished < 180 and undelivered(run["id"]) != "0":
        time.sleep(5)
    print(f"run finished; ThermaRoute caught up {time.time() - finished:.0f} s later; checking")

    ids = sql(f"select id from shipments where run_id = {run['id']} order by id").split()
    broken = [i for i in ids if not get(SERVERS[other], f"/api/shipments/{i}/audit/verify")["intact"]]
    twice = sql(f"""select count(*) - count(distinct (r.shipment_id, r.sequence)) from readings r
                    join shipments s on s.id = r.shipment_id where s.run_id = {run['id']}""")
    unexplained = sql(f"""
        with seqs as (
          select r.shipment_id, max(r.sequence) as last, count(distinct r.sequence) as got
          from readings r join shipments s on s.id = r.shipment_id where s.run_id = {run['id']} group by 1),
        reported as (
          select shipment_id, coalesce(sum((details->>'count')::int), 0) as missing
          from audit_log where kind = 'READINGS_MISSING' group by 1)
        select count(*) from seqs left join reported using (shipment_id)
        where seqs.last - seqs.got > coalesce(reported.missing, 0)""")
    not_delivered = undelivered(run["id"])
    print(f"audit trails broken:              {len(broken)} of {len(ids)}")
    print(f"readings stored twice:            {twice}")
    print(f"shipments with unreported gaps:   {unexplained}")
    print(f"shipments not delivered:          {not_delivered}")
    ok = not broken and twice == "0" and unexplained == "0" and not_delivered == "0"
    print("PASSED" if ok else "FAILED")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
