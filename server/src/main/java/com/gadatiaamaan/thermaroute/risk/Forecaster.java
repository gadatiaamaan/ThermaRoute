package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.delays.DelayModel.Route;
import com.gadatiaamaan.thermaroute.delays.Distribution;
import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.journey.Handling;
import com.gadatiaamaan.thermaroute.journey.Journey;
import com.gadatiaamaan.thermaroute.journey.LegTimes;
import com.gadatiaamaan.thermaroute.journey.Segment;
import com.gadatiaamaan.thermaroute.reference.Airport;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.risk.Picture.KnownLeg;
import com.gadatiaamaan.thermaroute.routing.Itinerary;
import com.gadatiaamaan.thermaroute.routing.RouteFinder;
import com.gadatiaamaan.thermaroute.simulation.LegStatus;
import com.gadatiaamaan.thermaroute.thermal.Conditioning;
import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.Sun;
import com.gadatiaamaan.thermaroute.thermal.Surroundings;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;

/**
 * Forecasts a shipment's remaining trip by playing it out many times (a Monte Carlo simulation).
 *
 * In each version, every flight still to leave gets a delay drawn from the delay model: the same-day model, which
 * knows how the airport is running and whether there are storms, for flights in the next six hours, and the
 * planning model for later ones. A drawn cancellation or a missed connection is rebooked onto the soonest flights,
 * as the airline would. The weather is the forecast plus an error that grows with how far ahead it is, and the
 * cargo hold's temperature is unknown within a few degrees. The container follows the heat model as specified,
 * starting from ThermaRoute's own estimate of it.
 *
 * Every version draws the same delay for the same flight, so different plans can be compared fairly: a plan only
 * looks better if it really avoids trouble, not because it was luckier.
 */
public final class Forecaster {

    private static final Duration STEP = Duration.ofMinutes(10);
    /** Flights leaving within this long use the same-day delay model. */
    private static final Duration SAME_DAY = Duration.ofHours(6);
    /** A forecast stops this long after now, however the trip goes. */
    private static final Duration LONGEST = Duration.ofHours(48);
    /** Holds only apply to flights leaving within this long of a live FAA report. */
    private static final Duration HOLDS_APPLY = Duration.ofHours(3);
    private static final int MOST_REBOOKINGS = 3;

    private final World world;
    private final int samples;
    private final RouteFinder routes;

    public Forecaster(World world, int samples) {
        this.world = world;
        this.samples = samples;
        this.routes = new RouteFinder(world.flights());
    }

    public Forecast forecast(Picture picture, Instant now, long seed) {
        if (picture.delivered()) {
            return certain(now, picture, RiskLevel.DELIVERED, 0);
        }
        if (picture.ruined()) {
            return certain(now, picture, RiskLevel.RUINED, 1);
        }
        var context = new Context(now);
        Product product = picture.product();
        double budget = product.stability().toMinutes();
        double stepMinutes = STEP.toMinutes();

        int ruined = 0;
        int withExcursion = 0;
        double[] minutesOut = new double[samples];
        long[] arrivals = new long[samples];
        List<Long> firstExcursions = new ArrayList<>();
        // Where the time out of range is spent, over every trip, and what ruined the ruined ones.
        Map<String, Double> outByPlace = new HashMap<>();
        Map<String, Double> ruinedBy = new HashMap<>();

        for (int k = 0; k < samples; k++) {
            long sampleSeed = seed * 0x9E3779B97F4A7C15L + k;
            List<LegTimes> times = sampleTimes(picture, context, sampleSeed);
            Journey journey = Journey.of(picture.tenderedAt(), picture.origin(), times, world::coolRoom,
                    picture.holds()::contains);
            Instant end = journey.delivered().isBefore(now.plus(LONGEST)) ? journey.delivered() : now.plus(LONGEST);

            // The box's packs may have started more or less melted than rated: draw how they did, for this trip.
            ContainerState state = Conditioning.possible(picture.container(), picture.estimate(),
                    new SplittableRandom(sampleSeed ^ 0x5DEECE66DL));
            Instant t = picture.estimateAt();
            double out = picture.minutesOut();
            boolean lost = false;
            Instant first = null;
            Map<String, Double> errors = new HashMap<>();
            Map<String, Double> outHere = new HashMap<>();
            Map<String, Double> cooled = new HashMap<>();
            Map<String, Double> warmed = new HashMap<>();
            Map<String, Double> blame = null;
            while (t.isBefore(end)) {
                Segment segment = journey.at(t);
                String where = segment.airport() + "|" + segment.place();
                double outside = outside(segment, t, now, sampleSeed, errors, product);
                double before = state.temperature();
                state = ThermalModel.step(picture.container(), Unit.NOMINAL, state, outside,
                        stepMinutes / 60.0, Surroundings.powered(segment.place()));
                t = t.plus(STEP);
                if (t.isAfter(now)) {
                    double change = state.temperature() - before;
                    (change < 0 ? cooled : warmed).merge(where, Math.abs(change), Double::sum);
                    if (!product.inRange(state.temperature())) {
                        out += stepMinutes;
                        outHere.merge(where, stepMinutes, Double::sum);
                        outByPlace.merge(where, stepMinutes, Double::sum);
                        if (first == null) {
                            first = t;
                        }
                    }
                }
                if (!lost && (product.beyondHardLimits(state.temperature()) || out >= budget)) {
                    lost = true;
                    // Past a hard limit, the places that took it there are to blame: those that cooled it, for a
                    // limit below the range. Out of range too long, the places it spent that time.
                    blame = !product.beyondHardLimits(state.temperature()) ? outHere
                            : state.temperature() < product.low() ? cooled : warmed;
                    blame = blame.isEmpty() ? outHere : new HashMap<>(blame);
                }
            }
            if (lost) {
                ruined++;
                addShares(ruinedBy, blame);
            }
            if (first != null) {
                withExcursion++;
                firstExcursions.add(first.getEpochSecond());
            }
            minutesOut[k] = out;
            arrivals[k] = journey.delivered().getEpochSecond();
        }

        Arrays.sort(minutesOut);
        Arrays.sort(arrivals);
        firstExcursions.sort(Long::compare);
        double chance = (double) ruined / samples;
        return new Forecast(now, samples, chance, (double) withExcursion / samples, percentile(minutesOut, 0.5),
                percentile(minutesOut, 0.9),
                firstExcursions.isEmpty() ? null : Instant.ofEpochSecond(firstExcursions.get(firstExcursions.size() / 2)),
                Instant.ofEpochSecond(arrivals[samples / 2]), Instant.ofEpochSecond(arrivals[(int) (samples * 0.9)]),
                RiskLevel.of(chance), causes(ruinedBy.isEmpty() ? outByPlace : ruinedBy));
    }

    // When each flight leaves and arrives, in one version of events.

    private List<LegTimes> sampleTimes(Picture picture, Context context, long sampleSeed) {
        Instant now = context.now;
        List<LegTimes> times = new ArrayList<>();
        Deque<KnownLeg> todo = new ArrayDeque<>(picture.activeLegs());
        Instant ready = null;
        int rebookings = 0;
        while (!todo.isEmpty()) {
            KnownLeg leg = todo.pollFirst();
            if (leg.status() == LegStatus.ARRIVED) {
                times.add(new LegTimes(leg.flightId(), leg.origin(), leg.destination(), leg.scheduledDeparture(),
                        leg.departedAt(), leg.arrivedAt()));
                ready = leg.arrivedAt();
                continue;
            }
            Flight flight = context.flight(leg.flightId());
            var random = new SplittableRandom(sampleSeed ^ leg.flightId().hashCode() * 0xBF58476D1CE4E5B9L);
            if (leg.status() == LegStatus.DEPARTED) {
                Instant arrival = leg.scheduledArrival().plus(Duration.between(leg.scheduledDeparture(), leg.departedAt()))
                        .plus(Duration.ofMinutes(gained(flight, random)));
                if (arrival.isBefore(now)) {
                    arrival = now.plus(Duration.ofMinutes(5));
                }
                times.add(new LegTimes(leg.flightId(), leg.origin(), leg.destination(), leg.scheduledDeparture(),
                        leg.departedAt(), arrival));
                ready = arrival;
                continue;
            }
            Instant rebookFrom = null;
            Instant departure = null;
            if (flight.cancellationKnownAt(now)) {
                rebookFrom = now;
            } else {
                double late = delay(flight, context, random);
                if (late < 0) {
                    rebookFrom = latest(now, flight.scheduledDeparture().minus(Flight.CANCELLATION_NOTICE));
                } else {
                    departure = flight.scheduledDeparture().plus(Duration.ofMinutes(Math.round(late)));
                    if (departure.isBefore(now)) {
                        departure = now.plus(Duration.ofMinutes(10));
                    }
                    if (ready != null && departure.isBefore(ready.plus(Handling.SHORTEST_CONNECTION))) {
                        rebookFrom = ready;
                        departure = null;
                    }
                }
            }
            if (departure != null) {
                Instant arrival = flight.scheduledArrival().plus(Duration.between(flight.scheduledDeparture(), departure))
                        .plus(Duration.ofMinutes(gained(flight, random)));
                times.add(new LegTimes(leg.flightId(), leg.origin(), leg.destination(), leg.scheduledDeparture(),
                        departure, arrival));
                ready = arrival;
                continue;
            }
            // Rebooked: the rest of the trip is replaced by the soonest flights that still go.
            todo.clear();
            if (rebookings++ == MOST_REBOOKINGS) {
                break;
            }
            Optional<Itinerary> next = context.rebook(leg.origin(), picture.destination(),
                    rebookFrom.plus(Handling.SHORTEST_CONNECTION), leg.flightId());
            if (next.isEmpty()) {
                break;
            }
            for (Flight f : next.get().flights()) {
                todo.addLast(new KnownLeg(f.id(), f.origin(), f.destination(), f.scheduledDeparture(),
                        f.scheduledArrival(), LegStatus.PLANNED, null, null));
            }
        }
        return times;
    }

    /** Minutes late, or -1 for a cancellation. */
    private double delay(Flight flight, Context context, SplittableRandom random) {
        Instant now = context.now;
        var zone = world.airports().get(flight.origin()).timeZone();
        Distribution distribution;
        if (Duration.between(now, flight.scheduledDeparture()).compareTo(SAME_DAY) <= 0) {
            Instant reference = flight.scheduledDeparture().isBefore(now.plus(Duration.ofHours(1)))
                    ? flight.scheduledDeparture() : now.plus(Duration.ofHours(1));
            distribution = world.delays().sameDay(flight.origin(), flight.carrier(), flight.scheduledDeparture(), zone,
                    context.running(flight.origin(), reference), context.storm(flight.origin(), reference));
        } else {
            distribution = world.delays().planning(flight.origin(), flight.carrier(), flight.scheduledDeparture(), zone);
        }
        double late = distribution.draw(random);
        if (late >= 0 && Duration.between(now, flight.scheduledDeparture()).compareTo(HOLDS_APPLY) <= 0) {
            late = Math.max(late, world.airportState().heldFor(flight.destination(), now).toMinutes());
        }
        return late;
    }

    /** Minutes made up (negative) or lost in the air, from how the route usually goes. */
    private long gained(Flight flight, SplittableRandom random) {
        Optional<Route> route = world.delays().route(flight.origin(), flight.destination());
        double minutes = route.map(r -> r.gainedInAir() + 0.5 * r.gainedInAirSpread() * random.nextGaussian()).orElse(0.0);
        return Math.round(Math.max(-40, Math.min(60, minutes)));
    }

    // The temperature around the container.

    private double outside(Segment segment, Instant t, Instant now, long sampleSeed, Map<String, Double> errors,
                           Product product) {
        if (segment.place() == Place.IN_FLIGHT) {
            var random = new SplittableRandom(sampleSeed ^ segment.flightId().hashCode());
            return Surroundings.HOLD_IN_FLIGHT + 3 * random.nextGaussian();
        }
        Airport airport = world.airports().get(segment.airport());
        double error = errors.computeIfAbsent(airport.code(),
                code -> new SplittableRandom(sampleSeed ^ code.hashCode() * 31L).nextGaussian());
        double hoursAhead = Math.max(0, Duration.between(now, t).toMinutes() / 60.0);
        var weather = world.weather().at(airport.code(), t);
        double air = weather.temperature() + error * forecastError(hoursAhead);
        return Surroundings.temperature(segment.place(), product.temperatureClass(), air, weather.cloud(),
                Sun.elevation(airport.latitude(), airport.longitude(), t));
    }

    /**
     * Typical error of a temperature forecast this many hours ahead, as a standard deviation in °C. Close to what
     * the National Weather Service achieves: about 1 °C for the next hour, growing to about 3 °C a day out.
     */
    static double forecastError(double hoursAhead) {
        return Math.min(3.5, 0.8 + 0.1 * hoursAhead);
    }

    // Helpers.

    private static Forecast certain(Instant now, Picture picture, RiskLevel level, double chance) {
        return new Forecast(now, 0, chance, 0, picture.minutesOut(), picture.minutesOut(), null, null, null, level,
                List.of());
    }

    /** Adds one trip's blame to the total, as shares of one, so every ruined trip counts the same. */
    private static void addShares(Map<String, Double> total, Map<String, Double> trip) {
        double sum = trip.values().stream().mapToDouble(Double::doubleValue).sum();
        if (sum > 0) {
            trip.forEach((where, amount) -> total.merge(where, amount / sum, Double::sum));
        }
    }

    /**
     * The places most to blame, each with its share: what ruined the trips that were ruined, or, if none was, where
     * the time out of range was spent.
     */
    private static List<Forecast.Cause> causes(Map<String, Double> byPlace) {
        double total = byPlace.values().stream().mapToDouble(Double::doubleValue).sum();
        if (total == 0) {
            return List.of();
        }
        return byPlace.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(3)
                .map(e -> {
                    String[] key = e.getKey().split("\\|");
                    return new Forecast.Cause(key[0], key[1], Math.round(e.getValue() / total * 100) / 100.0);
                }).toList();
    }

    private static double percentile(double[] sorted, double share) {
        return sorted[Math.min(sorted.length - 1, (int) (sorted.length * share))];
    }

    private static Instant latest(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    /** Things that are the same in every version of one forecast, worked out once. */
    private final class Context {
        final Instant now;
        final Map<String, Integer> running = new HashMap<>();
        final Map<String, Boolean> storms = new HashMap<>();
        final Map<String, Flight> flights = new HashMap<>();
        final Map<String, Optional<Itinerary>> rebookings = new LinkedHashMap<>();

        Context(Instant now) {
            this.now = now;
        }

        Flight flight(String id) {
            return flights.computeIfAbsent(id, key -> world.flights().find(key)
                    .orElseThrow(() -> new IllegalStateException("Flight " + key + " isn't on the board"))
                    .asKnownAt(now));
        }

        int running(String airport, Instant reference) {
            Instant rounded = Instant.ofEpochSecond(reference.getEpochSecond() / 600 * 600);
            return running.computeIfAbsent(airport + rounded, key -> world.airportState().running(airport, rounded));
        }

        boolean storm(String airport, Instant reference) {
            Instant rounded = Instant.ofEpochSecond(reference.getEpochSecond() / 600 * 600);
            return storms.computeIfAbsent(airport + rounded, key -> world.weather().thunderBetween(airport,
                    rounded.minus(Duration.ofHours(3)), rounded.minus(Duration.ofHours(1))));
        }

        Optional<Itinerary> rebook(String from, String to, Instant earliest, String avoid) {
            Instant rounded = Instant.ofEpochSecond(earliest.getEpochSecond() / 600 * 600);
            return rebookings.computeIfAbsent(from + to + rounded + avoid, key -> routes
                    .find(from, to, rounded, now, 1, f -> !f.id().equals(avoid)).stream().findFirst());
        }
    }
}
