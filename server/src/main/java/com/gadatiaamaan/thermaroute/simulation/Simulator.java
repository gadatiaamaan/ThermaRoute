package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.journey.Handling;
import com.gadatiaamaan.thermaroute.journey.Journey;
import com.gadatiaamaan.thermaroute.journey.LegTimes;
import com.gadatiaamaan.thermaroute.journey.Segment;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.reference.Airport;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.routing.Itinerary;
import com.gadatiaamaan.thermaroute.routing.RouteFinder;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.Sun;
import com.gadatiaamaan.thermaroute.thermal.Surroundings;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.weather.Conditions;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Moves shipments through the simulated world, a minute at a time.
 *
 * Flights leave and arrive when they really did on the replayed day. When a flight is cancelled, the airline books
 * the shipment on the soonest flights that still go, as airlines do for cargo. A shipment that lands too late for
 * its connection is rebooked the same way. Inside each container the temperature follows the heat model, with
 * the container's own small differences from its specification.
 *
 * Trackers take a reading every five minutes. Some stop sending in flight and send everything after landing.
 * Like any network, a few readings arrive twice or out of order. Every random choice comes from the shipment and
 * the reading's number, so the same run always plays out the same way.
 */
public final class Simulator {

    public static final Duration READING_INTERVAL = Duration.ofMinutes(5);
    private static final Duration STEP = Duration.ofMinutes(1);
    /** A diverted flight is taken to reach its destination this much later than it was due. */
    private static final Duration DIVERSION = Duration.ofHours(4);
    /** Share of readings the network holds back until after the next one. */
    private static final double DELAYED = 0.01;
    /** Share of readings the network delivers twice. */
    private static final double REPEATED = 0.005;

    private final World world;
    private final Map<String, Journey> journeys = new LinkedHashMap<>();

    public Simulator(World world) {
        this.world = world;
    }

    /** The trip is worked out again the next time it is needed, after its flights or holds change. */
    public void forget(String shipmentId) {
        journeys.remove(shipmentId);
    }

    /**
     * Works out everything that happens to the shipment until the given moment, in whole minutes: a part of a minute
     * left over waits for the next call. So the world is the same however finely it is stepped, and a recorded day
     * plays out the same every time.
     */
    public void advance(SimShipment s, Instant until, Output out) {
        TrueState state = s.state;
        Instant t = state.steppedTo;
        while (!state.delivered && !t.plus(STEP).isAfter(until)) {
            handleDisruptions(s, t, out);
            Segment segment = journey(s).at(t);
            move(s, segment, t, out);
            if (state.delivered) {
                break;
            }
            if (!t.isBefore(state.nextReading)) {
                takeReading(s, t, false, out);
                state.nextReading = state.nextReading.plus(READING_INTERVAL);
            }
            Instant next = t.plus(STEP);
            double hours = STEP.toSeconds() / 3600.0;
            state.container = ThermalModel.step(s.container, state.unit, state.container,
                    outside(s, segment, t), hours, Surroundings.powered(segment.place()));
            t = next;
        }
        if (!state.delivered) {
            state.steppedTo = t;
        }
        s.changed = true;
    }

    private Journey journey(SimShipment s) {
        return journeys.computeIfAbsent(s.id, id -> Journey.of(s.tenderedAt, s.origin, legTimes(s),
                world::coolRoom, s.state.holds::contains));
    }

    private List<LegTimes> legTimes(SimShipment s) {
        List<LegTimes> times = new ArrayList<>();
        for (Leg leg : s.activeLegs()) {
            Flight flight = flight(leg);
            Instant departure = flight.departure() != null ? flight.departure() : flight.scheduledDeparture();
            Instant arrival = arrivalOf(flight);
            times.add(new LegTimes(leg.flightId, leg.origin, leg.destination, leg.scheduledDeparture, departure, arrival));
        }
        return times;
    }

    private Flight flight(Leg leg) {
        return world.flights().find(leg.flightId)
                .orElseThrow(() -> new IllegalStateException("Flight " + leg.flightId + " isn't on the board"));
    }

    // Cancellations and missed connections.

    private void handleDisruptions(SimShipment s, Instant t, Output out) {
        Leg next = nextToFly(s);
        if (next == null || s.state.stranded) {
            return;
        }
        Flight flight = flight(next);
        if (flight.cancellationKnownAt(t)) {
            next.status = LegStatus.CANCELLED;
            next.changed = true;
            out.event(event(s, EventKind.FLIGHT_CANCELLED, t, next.flightId, details(
                    "flight", next.label(), "flightId", next.flightId, "from", next.origin, "to", next.destination,
                    "scheduledDeparture", next.scheduledDeparture.toString())));
            rebook(s, next.origin, t.plus(Handling.SHORTEST_CONNECTION), t, flight.id(), out);
        }
    }

    private void checkConnection(SimShipment s, Instant landed, Output out) {
        Leg next = nextToFly(s);
        if (next == null) {
            return;
        }
        Flight flight = flight(next);
        if (flight.departure() != null && flight.departure().isBefore(landed.plus(Handling.SHORTEST_CONNECTION))) {
            next.status = LegStatus.MISSED;
            next.changed = true;
            out.event(event(s, EventKind.CONNECTION_MISSED, landed, next.flightId, details(
                    "flight", next.label(), "flightId", next.flightId, "airport", next.origin,
                    "landed", landed.toString(), "departed", flight.departure().toString())));
            rebook(s, next.origin, landed.plus(Handling.SHORTEST_CONNECTION), landed, flight.id(), out);
        }
    }

    /** The airline puts the shipment on the soonest flights that still go, by their schedules. */
    private void rebook(SimShipment s, String airport, Instant earliest, Instant now, String avoid, Output out) {
        for (Leg leg : s.legs) {
            if (leg.status == LegStatus.PLANNED) {
                leg.status = LegStatus.REPLACED;
                leg.changed = true;
            }
        }
        List<Itinerary> found = new RouteFinder(world.flights()).find(airport, s.destination, earliest, now, 1,
                f -> !f.id().equals(avoid));
        if (found.isEmpty()) {
            s.state.stranded = true;
            out.event(event(s, EventKind.REBOOKED, now, "stranded", details(
                    "by", "AIRLINE", "airport", airport, "flights", List.of(), "stranded", true)));
        } else {
            Itinerary itinerary = found.getFirst();
            addLegs(s, itinerary, "AIRLINE");
            out.event(event(s, EventKind.REBOOKED, now, itinerary.first().id(), details(
                    "by", "AIRLINE", "airport", airport, "flights", describe(itinerary),
                    "scheduledArrival", itinerary.scheduledArrival().toString())));
        }
        forget(s.id);
    }

    /** Puts the shipment on new flights, which ThermaRoute or the airline chose. */
    public static void addLegs(SimShipment s, Itinerary itinerary, String by) {
        int position = s.legs.stream().mapToInt(leg -> leg.position).max().orElse(0);
        for (Flight flight : itinerary.flights()) {
            s.legs.add(Leg.of(++position, flight, by));
        }
    }

    public static List<Map<String, Object>> describe(Itinerary itinerary) {
        return itinerary.flights().stream().map(f -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("flight", f.label());
            m.put("flightId", f.id());
            m.put("from", f.origin());
            m.put("to", f.destination());
            m.put("scheduledDeparture", f.scheduledDeparture().toString());
            m.put("scheduledArrival", f.scheduledArrival().toString());
            return m;
        }).toList();
    }

    private static Leg nextToFly(SimShipment s) {
        for (Leg leg : s.legs) {
            if (leg.status == LegStatus.PLANNED) {
                return leg;
            }
        }
        return null;
    }

    // Moving from place to place.

    private void move(SimShipment s, Segment segment, Instant t, Output out) {
        TrueState state = s.state;
        if (state.place == Place.IN_FLIGHT
                && !(segment.place() == Place.IN_FLIGHT && Objects.equals(segment.flightId(), state.flightId))) {
            // The flight has landed. Record that first: it may show the connection was missed, which changes
            // the rest of the trip.
            arrive(s, out);
            segment = journey(s).at(t);
        }
        position(s, segment, t);
        if (segment.place() == state.place && Objects.equals(segment.airport(), state.airport)
                && Objects.equals(segment.flightId(), state.flightId)) {
            return;
        }
        boolean samePlace = segment.place() == state.place && Objects.equals(segment.airport(), state.airport);
        Instant at = segment.from().isAfter(t) ? t : segment.from();
        state.place = segment.place();
        state.airport = segment.airport();
        state.flightId = segment.flightId();

        if (segment.place() == Place.IN_FLIGHT) {
            Leg leg = legFor(s, segment.flightId());
            leg.status = LegStatus.DEPARTED;
            leg.departedAt = at;
            leg.changed = true;
            out.event(event(s, EventKind.DEPARTED, at, leg.flightId, details(
                    "flight", leg.label(), "flightId", leg.flightId, "from", leg.origin, "to", leg.destination,
                    "minutesLate", minutes(leg.scheduledDeparture, at))));
            return;
        }
        if (segment.place() == Place.DELIVERED) {
            state.delivered = true;
            state.steppedTo = at;
            takeReading(s, at, true, out);
            out.event(event(s, EventKind.DELIVERED, at, "delivered", details(
                    "airport", segment.airport(), "minutesAfterDue", minutes(s.dueAt, at))));
            return;
        }
        if (!samePlace) {
            out.event(event(s, EventKind.MOVED, at, state.place + "-" + at, details(
                    "place", state.place.name(), "airport", state.airport)));
        }
    }

    /** The flight the shipment is on lands: it is unloaded onto the apron of the destination. */
    private void arrive(SimShipment s, Output out) {
        Leg leg = lastDeparted(s);
        if (leg == null) {
            return;
        }
        Instant landed = arrivalOf(flight(leg));
        leg.status = LegStatus.ARRIVED;
        leg.arrivedAt = landed;
        leg.changed = true;
        out.event(event(s, EventKind.ARRIVED, landed, leg.flightId, details(
                "flight", leg.label(), "flightId", leg.flightId, "airport", leg.destination,
                "minutesLate", minutes(leg.scheduledArrival, landed))));
        TrueState state = s.state;
        state.place = Place.RAMP;
        state.airport = leg.destination;
        state.flightId = null;
        sendBuffer(s, out);
        checkConnection(s, landed, out);
        forget(s.id);
    }

    private static Instant arrivalOf(Flight flight) {
        if (flight.arrival() != null) {
            return flight.arrival();
        }
        if (flight.departure() != null) {
            return flight.departure().plus(flight.scheduledLength()).plus(DIVERSION);
        }
        return flight.scheduledArrival();
    }

    private static Leg legFor(SimShipment s, String flightId) {
        for (Leg leg : s.legs) {
            if (leg.flightId.equals(flightId) && leg.status.active()) {
                return leg;
            }
        }
        throw new IllegalStateException(s.id + " isn't booked on " + flightId);
    }

    private static Leg lastDeparted(SimShipment s) {
        for (Leg leg : s.legs) {
            if (leg.status == LegStatus.DEPARTED) {
                return leg;
            }
        }
        return null;
    }

    private void position(SimShipment s, Segment segment, Instant t) {
        Airports airports = world.airports();
        if (segment.place() == Place.IN_FLIGHT && segment.toward() != null) {
            double share = (double) Duration.between(segment.from(), t).toSeconds()
                    / Math.max(1, Duration.between(segment.from(), segment.to()).toSeconds());
            double[] point = Airports.along(airports.get(segment.airport()), airports.get(segment.toward()),
                    Math.max(0, Math.min(1, share)));
            s.state.latitude = point[0];
            s.state.longitude = point[1];
        } else {
            Airport at = airports.get(segment.airport());
            s.state.latitude = at.latitude();
            s.state.longitude = at.longitude();
        }
    }

    // The temperature around the container.

    private double outside(SimShipment s, Segment segment, Instant t) {
        if (segment.place() == Place.IN_FLIGHT) {
            return holdTemperature(segment.flightId());
        }
        Airport airport = world.airports().get(segment.airport());
        Conditions weather = world.weather().at(airport.code(), t);
        double sun = Sun.elevation(airport.latitude(), airport.longitude(), t);
        return Surroundings.temperature(segment.place(), s.product.temperatureClass(), weather.temperature(),
                weather.cloud(), sun);
    }

    /** Each plane's cargo hold runs a little warmer or cooler, between 9 and 19 °C. */
    static double holdTemperature(String flightId) {
        double share = Math.floorMod(flightId.hashCode() * 0x9E3779B9, 1000) / 1000.0;
        return Surroundings.HOLD_IN_FLIGHT - 5 + 10 * share;
    }

    // Tracker readings.

    private void takeReading(SimShipment s, Instant t, boolean last, Output out) {
        TrueState state = s.state;
        state.sequence++;
        // Drawn from the shipment's number, not its id, which names the run: so the same shipment on a replayed day,
        // or under the other policy, has the same tracker, with the same errors and the same late messages.
        var random = new SplittableRandom(s.number * 0x9E3779B97F4A7C15L + state.sequence);
        double measured = Math.round((state.container.temperature() + 0.15 * random.nextGaussian()) * 10) / 10.0;
        Segment segment = journey(s).at(t);
        double probe = Math.round((outside(s, segment, t) + 0.4 * random.nextGaussian()) * 10) / 10.0;
        Reading reading = new Reading(s.id, s.runId, s.product.code(), s.container.code(), state.sequence, t,
                measured, probe, state.place.name(), state.airport, state.latitude, state.longitude, last);

        if (last) {
            sendBuffer(s, out);
            if (state.delayed != null) {
                out.reading(state.delayed);
                state.delayed = null;
            }
            out.reading(reading);
            return;
        }
        if (s.buffersInFlight() && state.place == Place.IN_FLIGHT) {
            // A reading still waiting to be sent goes with the ones kept in flight, in order.
            if (state.delayed != null) {
                state.buffer.add(state.delayed);
                state.delayed = null;
            }
            state.buffer.add(reading);
            return;
        }
        sendBuffer(s, out);
        if (state.delayed != null) {
            out.reading(reading);
            out.reading(state.delayed);
            state.delayed = null;
        } else if (random.nextDouble() < DELAYED) {
            state.delayed = reading;
        } else {
            out.reading(reading);
        }
        if (random.nextDouble() < REPEATED) {
            out.reading(reading);
        }
    }

    private static void sendBuffer(SimShipment s, Output out) {
        s.state.buffer.forEach(out::reading);
        s.state.buffer.clear();
    }

    // Helpers.

    private static ShipmentEvent event(SimShipment s, EventKind kind, Instant at, String unique,
                                       Map<String, Object> details) {
        return ShipmentEvent.of(s.id, s.runId, kind, at, unique, details);
    }

    private static Map<String, Object> details(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                map.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return map;
    }

    private static long minutes(Instant expected, Instant actual) {
        return Duration.between(expected, actual).toMinutes();
    }
}
