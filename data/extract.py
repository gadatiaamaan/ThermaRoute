"""Step 1: keep the 2024 flights between ThermaRoute's airports, with every time converted to UTC.

Reads   data/raw/bts/bts_2024_<month>.zip   (Bureau of Transportation Statistics, On-Time Performance)
Writes  data/raw/flights_2024.parquet

The flight data gives scheduled times in each airport's local time, as hhmm with no date for the arrival.
Instead of guessing which day an arrival falls on, the scheduled arrival is the scheduled departure plus the
scheduled flight length, which the data also holds. Actual times are the scheduled ones plus the reported delays.
"""

import pathlib
import subprocess
import sys
import tempfile

import duckdb

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from airports import AIRPORTS, CODES

RAW = pathlib.Path(__file__).parent / "raw"
OUT = RAW / "flights_2024.parquet"


def main() -> None:
    db = duckdb.connect()
    db.execute("SET TimeZone = 'UTC'")
    db.execute("CREATE TABLE zones (code VARCHAR, tz VARCHAR)")
    db.executemany("INSERT INTO zones VALUES (?, ?)", [(c, AIRPORTS[c][0]) for c in CODES])
    codes = ", ".join(f"'{c}'" for c in CODES)

    parts = []
    with tempfile.TemporaryDirectory() as scratch:
        for month in range(1, 13):
            archive = RAW / "bts" / f"bts_2024_{month}.zip"
            csv = pathlib.Path(scratch) / f"{month}.csv"
            with open(csv, "wb") as out:
                subprocess.run(["unzip", "-p", str(archive), "*.csv"], stdout=out, check=True)
            part = pathlib.Path(scratch) / f"{month}.parquet"
            db.execute(f"""
                COPY (
                  SELECT
                    f.FlightDate                                        AS flight_date,
                    f.Reporting_Airline                                 AS carrier,
                    f.Flight_Number_Reporting_Airline                   AS flight_number,
                    f.Tail_Number                                       AS tail,
                    f.Origin                                            AS origin,
                    f.Dest                                              AS dest,
                    -- Scheduled departure: the local date and hhmm, read in the origin's time zone.
                    timezone(o.tz, f.FlightDate::TIMESTAMP
                        + to_minutes((f.CRSDepTime::INTEGER // 100) * 60 + f.CRSDepTime::INTEGER % 100))  AS sched_dep,
                    f.CRSElapsedTime::INTEGER                           AS sched_minutes,
                    f.DepDelay::INTEGER                                 AS dep_delay,
                    f.ArrDelay::INTEGER                                 AS arr_delay,
                    f.TaxiOut::INTEGER                                  AS taxi_out,
                    f.TaxiIn::INTEGER                                   AS taxi_in,
                    f.Cancelled = 1                                     AS cancelled,
                    f.CancellationCode                                  AS cancellation_code,
                    f.Diverted = 1                                      AS diverted,
                    f.Distance::INTEGER                                 AS distance_miles,
                    f.WeatherDelay::INTEGER                             AS weather_delay,
                    f.NASDelay::INTEGER                                 AS nas_delay
                  FROM read_csv('{csv}', header = true, all_varchar = false, ignore_errors = false,
                                types = {{'CancellationCode': 'VARCHAR', 'Tail_Number': 'VARCHAR'}}) f
                  JOIN zones o ON o.code = f.Origin
                  WHERE f.Origin IN ({codes}) AND f.Dest IN ({codes}) AND f.CRSElapsedTime IS NOT NULL
                ) TO '{part}' (FORMAT parquet)
            """)
            csv.unlink()
            count = db.execute(f"SELECT count(*) FROM '{part}'").fetchone()[0]
            print(f"2024-{month:02d}: {count:,} flights between the airports", flush=True)
            parts.append(str(part))

        files = ", ".join(f"'{p}'" for p in parts)
        db.execute(f"""
            COPY (
              SELECT *,
                     sched_dep + to_minutes(sched_minutes)                    AS sched_arr,
                     CASE WHEN NOT cancelled THEN sched_dep + to_minutes(dep_delay) END   AS actual_dep,
                     CASE WHEN NOT cancelled AND NOT diverted
                          THEN sched_dep + to_minutes(sched_minutes + arr_delay) END       AS actual_arr
              FROM read_parquet([{files}])
              ORDER BY sched_dep
            ) TO '{OUT}' (FORMAT parquet, COMPRESSION zstd)
        """)
    total = db.execute(f"SELECT count(*) FROM '{OUT}'").fetchone()[0]
    print(f"Wrote {OUT.name}: {total:,} flights")


if __name__ == "__main__":
    sys.exit(main())
