# Plan

What ThermaRoute has to do, what it leaves out, and how to tell that it works.

## The problem

Medicines that must stay cold, or at room temperature, travel as air cargo in insulated boxes with cold packs, or
under thermal blankets. Each box has a tracker, and most shipments arrive fine. The ones that don't are usually
caught at delivery, when the readings are downloaded and it is too late. The causes are known in advance, though:
a flight that will leave late on a hot afternoon, a connection in a city below freezing, a box that waits on the
ramp. An airline's cargo team could act on them, if it knew in time which shipments were in danger.

ThermaRoute is that warning, and the fix that goes with it.

## Promises

1. **No excursion goes unnoticed.** Every reading is checked, in order, even when readings arrive late, twice, or
   all at once after a flight. A reading that never arrives is reported, not ignored.
2. **Risk is known before the damage.** Every shipment on its way has a current chance of being ruined, from its
   own readings, its flights as they are known at the time, and the weather.
3. **A fix is recommended only when it clearly helps.** Holding in a cool room and rebooking are forecast on the
   same random draws as keeping the plan, and must lower the chance of ruin by at least 10 points and by at least a
   quarter.
4. **Someone always hears.** Alerts go to the station agent, then the duty manager, then quality assurance, if
   nobody acknowledges them in time.
5. **The record holds up.** Every event is in a hash-chained audit trail, no decision is saved before Kafka has
   its record, and a deviation report never states a number that isn't in the facts.
6. **A crash loses nothing.** A server or Kafka can stop mid-run; no reading is lost or stored twice.

## What it does

| Area | Behavior |
|---|---|
| Replay | Three real days of 2024: every flight between 17 US airports with its real delays and cancellations, and each airport's hourly weather. Or today, with live weather and airport status. |
| Shipments | Insulin, vaccines, frozen vaccines, antibodies and oncology tablets, in passive boxes of 24, 48 and 96 hours, frozen boxes, active containers and thermal blankets |
| Trackers | A reading every five minutes, with measurement error, some late, some repeated, and some kept in flight and sent on landing |
| Excursions | Start, end, peak, and time out of range against each product's allowance, from Kafka Streams |
| Forecasts | 300 possible trips, every 15 simulated minutes, from delay models tested on flights they never saw |
| Options | Keep the plan, hold in cool rooms until boarding, or rebook, each with its own forecast |
| Policies | Warn only, or warn and apply the recommended fix, at most twice for each shipment |
| Alerts | Excursion, risk, ruined, allowance half used, disruption, stranded, tracker silent, readings missing; escalated if not acknowledged |
| Reports | A deviation report for any shipment, by template or by Gemini, checked against the facts |
| Trends | The chance of an excursion by departure airport, month and hour, for each product and container |
| Dashboard | A live map, alerts, each shipment's temperatures, risk, options and audit trail, and the results |
| Monitoring | Prometheus metrics and a ready-made Grafana board |
| Demo | The same dashboard on Netlify, playing recorded runs, with no server |

## What it leaves out

- **Real trackers and airlines.** The world is simulated from real records. The messages ThermaRoute reads are in
  the form a real feed would have, but connecting to one is left out.
- **Lateness.** A fix is chosen only on the chance of ruin. A rebooking that arrives later is shown with its new
  arrival time, for a person to weigh.
- **Measured containers.** The heat model is tuned to behave like real containers, not measured from them, and
  doesn't model packing mistakes such as packs frozen too cold.
- **Accounts.** One team, with one API key.

## How we know it works

| Check | How |
|---|---|
| The heat model, handling, forecasts, options, escalation and reports | Unit tests |
| Whole days, from simulator to Kafka to the audit trail, with no false alerts | Integration tests against real Kafka and TimescaleDB |
| Forecasts are honest | Delay models tested on 196,578 held-out flights; [Models](MODELS.md) has the calibration |
| It saves medicine | Each day played with and without acting, in [Results](RESULTS.md) |
| A replay is the same world every time | A day replayed at three times the speed matched every reading |
| Nothing is lost in a crash | `scripts/crash-test.py` kills the leader, or Kafka, mid-run and checks the database |
| Speed | `scripts/load-test.py`, with results in [Results](RESULTS.md) |

## Cost

Everything is free and open source. The full system runs on one computer with Docker. The demo is a static site,
which fits Netlify's free plan, and Gemini's free tier is optional. No paid service, account, or credit card is
needed.
