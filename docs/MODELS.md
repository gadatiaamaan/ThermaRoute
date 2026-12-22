# Models

ThermaRoute uses three models: how late flights will be, how a container's temperature responds to what is around
it, and, from those two, how likely each shipment is to be ruined. This page describes each, what it is built
from, and how well it does.

## Flight delays

Built by `data/build.py` from the Bureau of Transportation Statistics' 2024 on-time records: 1,012,715 flights
between the 17 airports ThermaRoute covers. Every fifth day of each month (the 5th, 10th, 15th, 20th, 25th and
30th) is held out, so the models are tested on 196,578 flights they never saw.

A delay is described by its distribution, not a single number: the share of flights cancelled, 22 quantiles of how
late the rest left (the 5th to 95th percentiles in steps of five, then the 97.5th, 99th and 99.5th), and an
exponential tail beyond the last one. Drawing from it gives realistic delays, including the rare very long ones.

### The planning model

For a flight days away, all that is known is when and where it leaves. Flights are grouped by origin airport,
airline, month, and part of the day (before 06:00, 06:00 to 10:00, 10:00 to 14:00, 14:00 to 18:00, 18:00 to
21:00, and after 21:00, local time). A group needs at least 300 flights; a smaller one falls back to broader
groups, ending with all flights.

### The same-day model

On the day, more is known: how the airport is running. ThermaRoute looks at departures due between three hours and
ninety minutes earlier, and the share of them that were cancelled or left 30 or more minutes late, in four levels
(below 10%, 10 to 25%, 25 to 50%, above 50%; fewer than four departures means unknown). It also knows whether there
was thunder at the airport in the hour or two before. Flights are grouped by airport, that level, thunder, and part
of the day, falling back to all airports with the same level and thunder.

In a replay, the level comes from the recorded flights. With live data, it comes from the FAA's airport status
feed: a ground stop or ground delay program at the airport sets it.

### How well they do

Skill is the improvement in Brier score over always forecasting the overall share of late flights. It is modest,
as it is for anyone forecasting delays, and is honestly measured. The same-day model's knowledge of how the
airport is running was available for 86.7% of held-out flights.

| Late by | Share of flights | Planning skill | Same-day skill |
|---|---:|---:|---:|
| 15 min or more | 23.8% | 7.3% | 9.4% |
| 60 min or more | 9.7% | 4.2% | 8.0% |
| 180 min or more | 3.0% | 1.6% | 4.8% |

What matters more to ThermaRoute is that the spread is right, because its forecasts draw whole delays from these
distributions. 90.0% of held-out flights left no later than the planning model's 90th percentile, and 90.5% for
the same-day model, against 90% expected. The calibration tables below show the same thing at each threshold:
when the model says a share of flights will be late, about that share are.

**Late by 15 minutes or more** (23.8% of held-out flights). Brier score: airport average 0.1801, planning model 0.1679, same-day model 0.1640.

| Predicted (planning) | Actual | Flights | | Predicted (same day) | Actual | Flights |
|---:|---:|---:|---|---:|---:|---:|
| 8.6% | 8.5% | 16,527 | | 8.6% | 6.3% | 6,271 |
| 15.2% | 15.4% | 71,533 | | 15.4% | 14.7% | 81,330 |
| 24.7% | 24.2% | 53,595 | | 24.9% | 24.1% | 68,172 |
| 34.0% | 33.4% | 34,457 | | 34.5% | 34.2% | 18,643 |
| 44.1% | 43.4% | 12,724 | | 43.9% | 43.5% | 14,153 |
| 54.9% | 52.9% | 5,999 | | 54.3% | 52.6% | 1,500 |
| 63.1% | 60.1% | 1,474 | | 66.0% | 65.6% | 2,416 |
| 75.6% | 73.6% | 269 | | 73.4% | 68.3% | 3,121 |
|  | |  | | 87.9% | 91.2% | 806 |

**Late by 60 minutes or more** (9.7% of held-out flights). Brier score: airport average 0.0873, planning model 0.0838, same-day model 0.0805.

| Predicted (planning) | Actual | Flights | | Predicted (same day) | Actual | Flights |
|---:|---:|---:|---|---:|---:|---:|
| 5.9% | 5.8% | 120,160 | | 6.5% | 6.0% | 133,199 |
| 13.7% | 13.5% | 60,814 | | 13.5% | 13.1% | 50,384 |
| 24.1% | 23.4% | 11,732 | | 22.6% | 21.3% | 5,833 |
| 34.1% | 28.6% | 3,603 | | 35.4% | 34.9% | 1,747 |
| 51.4% | 46.3% | 229 | | 44.2% | 42.3% | 3,633 |
|  | |  | | 54.5% | 43.0% | 872 |
|  | |  | | 66.6% | 73.7% | 631 |
|  | |  | | 70.8% | 76.7% | 279 |

**Late by 180 minutes or more** (3.0% of held-out flights). Brier score: airport average 0.0290, planning model 0.0286, same-day model 0.0277.

| Predicted (planning) | Actual | Flights | | Predicted (same day) | Actual | Flights |
|---:|---:|---:|---|---:|---:|---:|
| 2.6% | 2.7% | 188,291 | | 2.5% | 2.4% | 188,834 |
| 12.8% | 10.4% | 7,927 | | 15.3% | 14.2% | 5,319 |
| 22.5% | 12.5% | 360 | | 24.9% | 21.4% | 1,893 |
|  | |  | | 35.8% | 41.0% | 278 |
|  | |  | | 42.4% | 50.8% | 254 |

## Weather

Hourly observations from each airport's weather station (ASOS, through Iowa State University's Mesonet) give, for
each airport and month, the usual temperature, cloud cover and chance of thunder at each hour, and how much
temperatures spread around the usual.

In a replay, the recorded observations are the weather the simulator uses. ThermaRoute's forecasts don't see them
exactly: they get the recorded temperature plus an error the size of a real forecast's, which grows with how far
ahead it looks (a standard deviation of 0.8 °C, plus 0.1 °C for each hour ahead, up to 3.5 °C). With live data,
ThermaRoute reads current reports (METAR) and forecasts (TAF) from aviationweather.gov. US forecasts give cloud and
storms but almost never temperature, so the temperature later in the day is the latest report plus the usual change
from now to then at that airport: if it is 3 °C warmer than usual now, it stays 3 °C warmer than usual.

## Container temperature

Each container is modelled as a mass that moves toward the temperature around it, with a time constant for how
quickly. Passive boxes have cold packs that melt at a set temperature: while any pack is unmelted, the inside stays
at that temperature and the heat goes into melting. Cold outside refreezes them. This is the enthalpy method, and
heat is conserved however the time is divided into steps.

| Container | Holds | Time constant | Qualified for | Notes |
|---|---|---:|---:|---|
| Thermal blanket | Room temperature | 1.5 h | | Only slows change down |
| Passive box, 24 hours | 2 to 8 °C, packs at 5 °C | 3.5 h | 24 h at 30 °C | Packed 20% melted |
| Passive box, 48 hours | 2 to 8 °C, packs at 5 °C | 5 h | 48 h at 30 °C | Packed 20% melted |
| Passive box, 96 hours | 2 to 8 °C, packs at 5 °C | 8 h | 96 h at 30 °C | Packed 20% melted |
| Frozen box, 72 hours | Packs at −20 °C | 8 h | 72 h at 30 °C | Packed 20% melted |
| Active container | Set to 5 °C | 10 h | 100 h of battery | Charges in 5 h when plugged in |

The pack's capacity is worked out so that a box lasts exactly its qualified time at 30 °C, which is how such boxes
are rated. In the simulation, each container's insulation and packs are a little better or worse than rated (a
standard deviation of 5%), which only the simulation knows; ThermaRoute's forecasts assume the rating.

Boxes are rated with their packs 20% melted, but packs are sometimes conditioned too briefly, or a packed box waits
on a warm dock before pickup. Nothing shows it from outside, because the inside stays at the packs' melting point
until the last of them melts. In the simulation, each box starts anywhere from 5% to 55% melted. ThermaRoute's
forecasts know that spread but not the box, so each of their trips draws how the box was packed, until a reading
shows the packs are spent.

Shippers pack for the trip they expect: of the shipments planned to take 14 hours or less, half of the insulin and
vaccine, and three in ten of the antibodies, go in 24-hour boxes, which are cheaper and have little to spare if the
trip runs long. Room-temperature tablets travel
under thermal blankets, which only slow change down; they are where most of the risk is.

What is around a container depends on where it is:

| Where | Temperature |
|---|---|
| Cool room | 5 °C, or 20 °C for room-temperature products |
| Warehouse | Halfway between the air and 21 °C |
| Ramp | The air, plus up to 12 °C of sun, by the sun's height, less 75% under full cloud |
| Hold, on the ground | 0.85 × air + 0.15 × 18 °C, plus a quarter of the sun's heating: holds aren't cooled on the ground |
| Hold, in flight | Usually 14 °C, between about 9 and 19 °C on different flights |

The sun's height comes from NOAA's solar position formulas for the airport and time.

## Handling

Cargo goes out to the aircraft 65 minutes before scheduled departure and waits 45 minutes on the apron before
loading. Delays are usually announced a little at a time, so up to two and a half hours of a delay catches cargo
already out, and it waits loaded in the plane at the gate; only the part beyond that is known in time to keep it
inside. A cool-room hold, one of ThermaRoute's options, keeps it inside until 35
minutes before the flight actually leaves, with 15 minutes on the apron. Unloading takes 40 minutes and handing over
to the consignee 60. Connections need at least 60 minutes; 90 are planned. Airlines know of a cancellation two
hours ahead, and rebook a shipment on the soonest flights that arrive first.

## Products

The limits are illustrative, not any real product's labelling.

| Product | Label range | Ruined beyond | Time allowed out of range |
|---|---|---|---:|
| Insulin pens | 2 to 8 °C | 0 or 30 °C | 24 h |
| Monoclonal antibody vials | 2 to 8 °C | 0 or 25 °C | 8 h |
| Influenza vaccine | 2 to 8 °C | 0 or 25 °C | 4 h |
| Oncology tablets | 15 to 25 °C | 2 or 30 °C | 24 h |
| Frozen vaccine | −25 to −15 °C | −50 or −5 °C | 2 h |

A shipment is ruined when its total time out of range passes the allowance, or the moment it passes a limit.

## The forecast

Every 15 simulated minutes, and right after any change to its plan, ThermaRoute plays out the rest of each
shipment's trip 300 times, ten minutes at a time, for up to 48 hours:

- It starts from its estimate of the container: the last reading's temperature and, from the heat model run between
  readings, how much of the packs has melted or how much battery is left. A reading clearly above or below the
  packs' melting point says they are all melted or all frozen. Until then, each trip draws how the box was packed.
- Each flight's delay is drawn from the same-day model if it leaves within six hours, and the planning model
  otherwise. A drawn cancellation or missed connection is rebooked the way an airline would, up to three times.
- Each airport's weather is the forecast plus one drawn error for the whole trip, so a hot afternoon stays hot.
- The hold temperature in flight is drawn for each flight.

The chance of ruin is the share of the 300 trips in which the shipment is ruined. The forecast also gives the
chance of any excursion, the likely and late arrival times, and what to blame: the places that took it past a hard
limit in the trips where it was ruined that way (those that cooled it, for a limit below its range), or where it
spent its time out of range in those ruined by time. A trip where tablets cool on a January ramp and cross 2 °C a
minute after being taken inside blames the ramp, not the warm room. With no trip ruined, it gives where the time
out of range would be spent.

| Chance of ruin | Level |
|---|---|
| Below 5% | On track |
| 5 to 20% | Watch |
| 20 to 50% | At risk |
| 50% or more | Critical |

### Options

For a shipment at risk, ThermaRoute forecasts what it could do, all on the same random draws, so the differences
come from the choice and not from chance:

- **Keep the plan.**
- **Hold in cool rooms** at the airports ahead that have one.
- **Rebook** from the next airport it will be on the ground at, onto up to three other routes, leaving at least 45
  minutes from now and not on the flight it is booked on.

It recommends a choice only if it lowers the chance of ruin by at least 10 points and by at least a quarter, so it
doesn't move shipments for small or uncertain gains. With the ACT policy, it applies the recommendation by itself,
at most twice for each shipment.

### Departure risk trends

The Trends page uses the same heat model, the planning delay model and the usual weather to play out a departure
400 times for each airport, month and hour: two hours inside, out to the ramp, into the hold, any delay, and two
hours of flight.
