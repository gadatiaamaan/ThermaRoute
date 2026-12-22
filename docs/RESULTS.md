# Results

Does ThermaRoute save medicine, and does it hold up? This page answers both from measured runs, and says how to
repeat each one.

## With and without ThermaRoute acting

Each day was played twice, with the same 150 shipments (seed 2024), the same recorded flights and weather, and the
same random draws:

- **Warns only.** ThermaRoute watches, forecasts and raises alerts, and nobody acts on them.
- **Warns and acts.** Its duty rules also apply the recommended fix, a cool-room hold or another flight, when a
  shipment's chance of ruin reaches 20% and the fix lowers it by at least 10 points and by at least a quarter, at
  most twice for each shipment.

| Day | ThermaRoute | Ruined | Value lost | Out of range at all | Time out of range | Fixes applied |
|---|---|---:|---:|---:|---:|---:|
| Arctic blast | Warns only | 13 | $6.19M | 41 of 150 | 307 h | 0 |
|  | Warns and acts | 1 | $0.18M | 41 of 150 | 268 h | 28 |
| Heat wave and the global IT outage | Warns only | 2 | $1.68M | 28 of 150 | 80 h | 0 |
|  | Warns and acts | 0 | $0 | 26 of 150 | 67 h | 7 |
| An ordinary day | Warns only | 1 | $0.19M | 36 of 150 | 117 h | 0 |
|  | Warns and acts | 0 | $0 | 36 of 150 | 118 h | 1 |

Across the 3 days: 16 shipments ruined when ThermaRoute only warns, 1 when it acts, and $7.88M of medicine not lost.

**The heat wave and the CrowdStrike outage, 19 July.** Both shipments ruined were oncology tablets under thermal
blankets leaving Houston in the afternoon heat. One was booked on UA 722 to Charlotte, which left three hours
late; the tablets waited in the plane's unconditioned hold on the ground, and reached 30.2 °C, past their 30 °C
limit, before it took off. When acting, ThermaRoute saw the risk building and held both in Houston's cool room
until 35 minutes before departure, instead of sending them out to the apron on schedule. Neither was ruined.

**The arctic blast, 16 January.** The coldest day of the three, and the costliest. Thirteen shipments of tablets
were chilled below 2 °C, their lower limit, mostly in the unheated holds of planes waiting to leave, in Chicago,
Indianapolis, Raleigh, Dallas and Philadelphia. Acting saved twelve of them, mostly by holding them in cool rooms,
kept at 20 °C for tablets, until boarding, and a few by rebooking. The thirteenth, from Raleigh to Chicago, cooled
in Raleigh's warehouse and then on Chicago's ramp after landing. Before it left, its chance of ruin hovered around
20%, and no fix lowered it enough to be recommended; by the time it rose to 57%, it had landed, and there was
nothing left to change. It was lost both ways, by a tenth of a degree.

In another recording of this day, one rebooking went wrong. Tablets bound from Charlotte to Denver were moved onto
an earlier flight through San Francisco, to keep them off a freezing ramp, and sat in its hold when it left two and
a half hours late, a delay nobody knew of when the choice was made. A fix is a bet made on what is known at the
time; the forecast's 300 trips include delays like this one, and this time the bet lost.

**An ordinary day, 16 October.** One shipment was ruined: tablets from San Francisco to Raleigh, changing planes in
Phoenix in the afternoon, which reached 30.2 °C on the ramp there. As soon as it was booked, ThermaRoute forecast
an 86% chance of ruin, mostly from the ramp in Phoenix, and, when acting, rebooked it through Dallas. It arrived
more than five hours before it was due.

**What differs between runs.** The world plays out the same in every run of a day: the same flights, weather,
trackers and tracker errors, stepped in whole simulated minutes. So a warn-only run always gives the same result:
replayed at 900 times real speed instead of 300, with Kafka stalling and restarting partway through, the arctic
blast gave the same 13 ruined shipments, and all 22,617 readings were the same to the tenth of a degree. When
ThermaRoute acts, what it does depends on when each forecast happens to run, which follows the real clock, so
acting runs of the same day can differ by a fix or two, as a real operation's would.

ThermaRoute weighs only the chance of ruin. A rebooking can deliver later than planned, and it doesn't weigh that
against the risk; the option's explanation gives the new arrival time, for a person to judge.

### What this doesn't show

- **Insulated boxes never went out of range**, on any day, with or without ThermaRoute. A passive box's cold packs
  hold the inside at their melting point until the last of them melts, and none of these trips ran long enough,
  even with packs that started up to 55% melted. The risk is in what travels under a thermal blanket, which in
  this simulation is room-temperature tablets. In practice, boxes fail on trips far longer than planned, or when
  packed badly in ways this model doesn't cover, such as packs frozen too cold.
- **One set of shipments.** Each day uses one draw of 150 shipments. A different seed gives different shipments
  and a different count of ruined ones; the comparison is fair because both policies face the same draw.
- **The heat model is simplified**, tuned to behave like real containers rather than measured from them. The
  flights, delays, cancellations and weather are real 2024 records.

To repeat: start the stack, then `python3 scripts/record-demo.py` plays every day with both policies (about an
hour), and `python3 scripts/results-table.py` prints the table above.

## Crash tests

`scripts/crash-test.py` starts a day with 100 shipments at 600 times real speed, waits for the evening rush, kills
something without warning (`docker kill`), and lets the day finish. Then it checks, from the database, that every
shipment's audit trail verifies, no reading was stored twice, no reading went missing without the excursion
detector reporting it, and every shipment the simulation delivered is recorded by ThermaRoute as delivered.

**Killing the leading server.** The other server took over in 1.5 seconds; in earlier runs, between 0.1 and 1.5.

```
at 18:02 simulated, with 3,454 readings stored: killing server-2
server-1 took over after 1.5 s
run finished; ThermaRoute caught up 1 s later; checking
audit trails broken:              0 of 100
readings stored twice:            0
shipments with unreported gaps:   0
shipments not delivered:          0
PASSED
```

**Killing Kafka for 30 seconds.** The simulation waited for Kafka, the consumers picked up where they had
stopped, and the excursion detector, whose state is kept in Kafka, carried on with exactly-once processing.

```
at 18:13 simulated, with 3,592 readings stored: killing Kafka for 30 s
Kafka is back
run finished; ThermaRoute caught up 1 s later; checking
audit trails broken:              0 of 100
readings stored twice:            0
shipments with unreported gaps:   0
shipments not delivered:          0
PASSED
```

## Load test

`scripts/load-test.py` plays the CrowdStrike day with 250, 500 and 1,000 shipments at 300 times real speed (five
simulated minutes a second), and measures for a minute from 18:00 UTC, when most shipments are on their way. Both
servers, Kafka and TimescaleDB ran in Docker on one 2019 laptop: a 4-core Intel i5 with 8 GB of memory, 4 GB of it
for Docker.

| shipments | on the way | readings per second | forecasts per second | simulated minutes per second | asked for | most consumer lag | forecast p95, ms | CPU busy |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 250 | 191 | 165 | 101 | 4.7 | 5.0 | 0 | 130 | 40% |
| 500 | 382 | 324 | 195 | 4.6 | 5.0 | 0 | 130 | 58% |
| 1,000 | 748 | 454 | 199 | 3.4 | 5.0 | 0 | 134 | 66% |

[exited with code 0]

- **Reading and recording keep up.** Consumer lag stayed at zero: at 454 readings a second, every reading was
  stored, and every event recorded, as it arrived.
- **Forecasting is the limit.** The leader forecasts about 200 shipments a second, each one 300 possible trips.
  At 300 times real speed, every shipment needs a new forecast every few simulated minutes of real time, so past
  about 500 shipments on the way the forecasts and the simulation compete for the leader's CPU, and the simulation
  falls behind the speed asked of it: 3.4 simulated minutes a second instead of 5.
- **At real speed this is far from a limit.** Forecasting every shipment every 15 minutes, 200 forecasts a second
  would cover 180,000 shipments on the way at once. The simulation, which stands in for the world, runs on the
  same leader only because this is a demonstration.

To repeat: `docker compose up -d --build`, then `python3 scripts/load-test.py`.
