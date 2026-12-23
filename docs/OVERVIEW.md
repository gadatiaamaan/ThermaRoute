# ThermaRoute at a Glance

**A system that watches medicine shipped by air, sees which shipments heat, cold or a delayed flight will ruin, and
works out what would save them, in time to do it.**

---

## In plain terms

Insulin, vaccines and many cancer drugs must stay within a temperature range all the way from the factory to the
pharmacy. Most of the journey is easy. The danger is in the gaps: a box waiting on an airport ramp in July, or in
the hold of a plane that sits at the gate for three hours in January. A shipment out of range too long, or past
its hard limit even once, can't be used, and a single box can be worth hundreds of thousands of dollars.

Picture oncology tablets flying from Houston to Charlotte on the afternoon of 19 July 2024, the day a faulty
CrowdStrike update grounded airlines worldwide. Their flight leaves three hours late, and they spend those hours in
the plane's unconditioned hold, on a 32 °C afternoon in the sun. By take-off they are ruined, and nobody finds out until delivery.

ThermaRoute watches every shipment while it travels:

- **It reads each tracker** as its readings arrive, and notices the moment a shipment leaves its range.
- **It looks ahead.** It plays out the rest of each trip 300 times, with flight delays and the weather, and says
  how likely the shipment is to be ruined, and where.
- **It finds the fix.** It compares keeping the plan with holding the shipment in a cool room until boarding, or
  moving it to another flight, and recommends one only if it clearly helps.
- **It tells the right person,** and goes up the chain if nobody answers: station agent, duty manager, quality
  assurance.
- **It keeps the record.** Every event goes into an audit trail that shows any tampering, and the deviation report
  writes itself from it.

In the Houston case, ThermaRoute saw the risk building hours ahead and held the tablets in Houston's cool room until
35 minutes before departure. They arrived in range.

## For engineers

**Java 21** and **Spring Boot 3.5**, with **Kafka** and **Kafka Streams**, **TimescaleDB** (PostgreSQL 17), and a
**React 19 + TypeScript** dashboard. A **Python** and **DuckDB** pipeline builds the delay models and replay days
from public data.

- **The world and the system never share state.** A simulator plays a real day of 2024: every flight between 17
  US airports, with its real delays and cancellations, and each airport's hourly weather. ThermaRoute learns only
  what a real system would, from tracker readings (some late, some repeated, some held until landing) and airline
  messages on Kafka. Its decisions reach the world as commands, as they would reach the people on the ramp.
- **Exactly-once stream processing:** a Kafka Streams application turns readings into excursions, in order, even
  when readings arrive out of order or twice.
- **Monte Carlo forecasts** that never see the future: a delay is unknown until the flight leaves. Options are
  compared on the same random draws, so one doesn't win by luck.
- **Leader election with a PostgreSQL advisory lock:** two servers share the reading of Kafka; one runs the
  simulation and forecasts, and the other takes over within two seconds if it stops.
- **A hash-chained audit trail,** verifiable at any time, and decisions saved only once Kafka has their record.
- **Reports checked against the facts:** written by a template, or by Gemini with a free key, with every number,
  time, flight and airport checked before a model's report is used.

---

## A two-minute tour

Everything below works in the [demo](https://thermaroute.netlify.app), in the browser.

| Step | What it shows |
|---|---|
| **Pick the arctic blast, warn only, and press play** | Shipments moving across the map, and tablets chilling below 2 °C in unheated holds |
| **Switch to warn and act** | The same day, with ThermaRoute holding shipments in cool rooms; one ruined instead of thirteen |
| **Click a shipment** | Its temperatures, its chance of ruin over time, the fix applied, and its audit trail |
| **Open With and without** | All three days side by side |
| **Open Trends** | Which departures are riskiest, by airport, month and hour |

---

## Questions and answers

**Does it actually save anything?**
Each of three days was played twice with the same 150 shipments: once with ThermaRoute only warning, once with it
also applying the fix it recommends. Warning only, 16 shipments were ruined, worth $8.06M. Acting, 1 was, worth
$0.18M. [Results](RESULTS.md) has the story of each day, including a fix that backfired.

**How do you know the forecasts are any good?**
The delay models were built from a million 2024 flights and tested on 196,578 flights they never saw. They say
modestly more than an airport's average, which is honest for delay forecasting, but their spread is right: 90.0%
of held-out flights left no later than the model's 90th percentile, against 90% expected. That spread is what the
forecasts draw from. [Models](MODELS.md) has the calibration tables.

**What happens if a server or Kafka crashes?**
A script kills the leading server partway through a day, and another kills Kafka for 30 seconds. In both, every
audit trail verified, no reading was stored twice, and every delivered shipment was recorded as delivered. Both
can be repeated with one command.

**What were the hardest problems?**
- **False alarms.** The first recording of the heat wave raised 182 "tracker silent" alerts for trackers that were
  fine. Some trackers keep their readings during a flight and send them on landing, and some partitions of Kafka
  run behind others. ThermaRoute now judges silence by the newest reading it has received, starts the clock for
  those trackers at landing, and allows ten seconds for a slow partition. It has raised none since.
- **A replay that didn't replay.** The same day, played twice with nothing acting on it, ruined 11 shipments one
  time and 12 the next. The simulator stepped to wherever the real clock had reached, and drew each tracker's
  errors from an id that named the run. Both are fixed: the world now steps in whole simulated minutes, and a
  replay at three times the speed matches the first to the tenth of a degree, all 22,617 readings.
- **Blaming the wrong place.** Tablets chilled on a freezing ramp in Chicago, then carried into a 20 °C room, were
  said to be at risk "mostly from the cool room", because the forecast blamed wherever they spent time out of
  range. It now blames the places that pushed them past the limit.

**Why Kafka and Kafka Streams?**
Readings arrive late, twice, and out of order, and a missed excursion is a ruined shipment nobody hears about.
Kafka keeps each shipment's messages in order on one partition, lets two servers share the work, and keeps
everything while a server restarts. Kafka Streams keeps each shipment's monitor in a fault-tolerant store and
processes each reading exactly once. [Architecture](ARCHITECTURE.md) covers the trade-offs.

**Is the online demo the real system?**
The dashboard is the same one, playing runs recorded from the real system, because free static hosting can't run
Java, Kafka or a database. The full system runs on any computer with Docker, on the recorded days or on today's
live weather and airport status.

**What's next?**
Weighing a rebooking's lateness against its risk, real tracker feeds in a standard format, and forecasts of how
long a passive box's packs will last from the shipper's packing records.

---

## Key facts

| | |
|---|---|
| **Stack** | Java 21, Spring Boot 3.5, Kafka 3.9, Kafka Streams, TimescaleDB, React 19, TypeScript, Python, DuckDB, Docker, Prometheus, Grafana |
| **Data** | Every 2024 flight between 17 US airports, from the Bureau of Transportation Statistics, and each airport's hourly weather, from the Iowa Environmental Mesonet |
| **Tests** | 94 server tests, 2 of them whole days end to end against real Kafka and TimescaleDB; 11 tests for the dashboard |
| **Speed** | About 450 readings and 200 forecasts a second on one 2019 laptop, with no backlog |
| **Cost** | Free to run and to host |
| **License** | MIT |

## Links

- **Demo:** [thermaroute.netlify.app](https://thermaroute.netlify.app)
- **Source code:** [github.com/gadatiaamaan/ThermaRoute](https://github.com/gadatiaamaan/ThermaRoute)
- **Design:** [ARCHITECTURE.md](ARCHITECTURE.md)
- **Results:** [RESULTS.md](RESULTS.md)
- **Run it yourself:** [SETUP.md](SETUP.md)
