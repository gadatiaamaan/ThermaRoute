#!/usr/bin/env bash
# Step 0: download the public data ThermaRoute is built from, into data/raw/. About 400 MB; it takes a few minutes.
#
#   bash data/download.sh
#
# Then:  python3 data/extract.py && python3 data/build.py   (needs: pip install duckdb)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p raw/bts raw/weather

AGENT="ThermaRoute (open-source cold chain monitor)"
AIRPORTS="ATL BOS CLT DEN DFW EWR IAH IND JFK LAX MIA ORD PHL PHX RDU SFO SEA"

# Airport names, coordinates and time zones, from OurAirports (public domain).
curl -sSfL -A "$AGENT" -o raw/airports.csv https://davidmegginson.github.io/ourairports-data/airports.csv

# Every US domestic flight of 2024, from the Bureau of Transportation Statistics' On-Time Performance data.
for month in $(seq 1 12); do
  file="raw/bts/bts_2024_${month}.zip"
  [ -s "$file" ] && continue
  echo "flights, month $month"
  curl -sSfL -A "$AGENT" -o "$file" \
    "https://transtats.bts.gov/PREZIP/On_Time_Reporting_Carrier_On_Time_Performance_1987_present_2024_${month}.zip"
done

# Hourly weather at each airport's station (routine and special reports), from the Iowa Environmental Mesonet.
# It limits how often it can be asked, so wait between airports and try again if a file comes back empty.
for code in $AIRPORTS; do
  file="raw/weather/asos_${code}.csv"
  for attempt in 1 2 3 4 5; do
    [ -s "$file" ] && [ "$(wc -l < "$file")" -gt 1000 ] && break
    echo "weather, $code (try $attempt)"
    curl -sSfL -A "$AGENT" -o "$file" \
      "https://mesonet.agron.iastate.edu/cgi-bin/request/asos.py?station=${code}&data=tmpf&data=skyc1&data=skyc2&data=wxcodes&year1=2024&month1=1&day1=1&year2=2025&month2=1&day2=2&tz=Etc/UTC&format=onlycomma&latlon=no&missing=M&trace=T&direct=no&report_type=3" || true
    sleep $((attempt * 10))
  done
done
echo "done"
