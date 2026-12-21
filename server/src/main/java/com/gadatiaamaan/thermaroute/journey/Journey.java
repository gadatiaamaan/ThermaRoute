package com.gadatiaamaan.thermaroute.journey;

import com.gadatiaamaan.thermaroute.thermal.Place;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Where a shipment is at every moment of its trip, worked out from when its flights leave and arrive. The
 * simulation and the forecasts both use this, so a forecast follows exactly the rules the shipment lives by.
 */
public final class Journey {

    private final List<Segment> segments;

    private Journey(List<Segment> segments) {
        this.segments = List.copyOf(segments);
    }

    /**
     * @param start    when the trip starts: at the origin airport, handed to the airline
     * @param origin   where it starts
     * @param legs     its flights, in order, with when each leaves and arrives
     * @param coolRoom which airports have a cool room
     * @param hold     whether a cool-room hold has been asked for at each airport
     */
    public static Journey of(Instant start, String origin, List<LegTimes> legs, Predicate<String> coolRoom,
                             Predicate<String> hold) {
        List<Segment> out = new ArrayList<>();
        Instant ready = start;
        String airport = origin;
        boolean justLanded = false;
        for (LegTimes leg : legs) {
            Instant departure = leg.departure();
            boolean held = hold.test(airport) && coolRoom.test(airport);
            Instant toApron;
            Duration onApron;
            if (held) {
                toApron = departure.minus(Handling.HOLD_OUT_BEFORE_DEPARTURE);
                onApron = Handling.HOLD_ON_APRON;
            } else {
                long delayMinutes = Math.max(0, Duration.between(leg.scheduledDeparture(), departure).toMinutes());
                long knownInTime = Math.max(0, delayMinutes - Handling.DELAY_THAT_CATCHES_CARGO.toMinutes());
                toApron = leg.scheduledDeparture().minus(Handling.OUT_BEFORE_DEPARTURE).plus(Duration.ofMinutes(knownInTime));
                onApron = Handling.ON_APRON;
            }
            if (justLanded) {
                // Unloaded from the last flight first. If the connection is too short to go inside, the cargo is
                // moved across the apron from one plane to the other.
                Instant unloaded = ready.plus(Handling.UNLOADING);
                if (!unloaded.isBefore(toApron)) {
                    add(out, ready, departure.minus(Duration.ofMinutes(20)), Place.RAMP, airport, leg.flightId());
                    add(out, departure.minus(Duration.ofMinutes(20)), departure, Place.AIRCRAFT_GROUND, airport, leg.flightId());
                    add(out, departure, leg.arrival(), Place.IN_FLIGHT, airport, leg.destination(), leg.flightId());
                    ready = leg.arrival();
                    airport = leg.destination();
                    continue;
                }
                add(out, ready, unloaded, Place.RAMP, airport, leg.flightId());
                ready = unloaded;
            }
            Instant loaded = toApron.plus(onApron);
            if (loaded.isAfter(departure)) {
                loaded = departure;
            }
            if (toApron.isBefore(ready)) {
                toApron = ready;
            }
            add(out, ready, toApron, inside(airport, coolRoom), airport, leg.flightId());
            add(out, toApron, loaded, Place.RAMP, airport, leg.flightId());
            add(out, loaded, departure, Place.AIRCRAFT_GROUND, airport, leg.flightId());
            add(out, departure, leg.arrival(), Place.IN_FLIGHT, airport, leg.destination(), leg.flightId());
            ready = leg.arrival();
            airport = leg.destination();
            justLanded = true;
        }
        if (justLanded) {
            Instant unloaded = ready.plus(Handling.UNLOADING);
            add(out, ready, unloaded, Place.RAMP, airport, null);
            add(out, unloaded, unloaded.plus(Handling.HANDOVER), inside(airport, coolRoom), airport, null);
            ready = unloaded.plus(Handling.HANDOVER);
        }
        out.add(new Segment(ready, Instant.MAX, legs.isEmpty() ? inside(airport, coolRoom) : Place.DELIVERED,
                airport, null, null));
        return new Journey(out);
    }

    private static Place inside(String airport, Predicate<String> coolRoom) {
        return coolRoom.test(airport) ? Place.COOL_ROOM : Place.WAREHOUSE;
    }

    private static void add(List<Segment> out, Instant from, Instant to, Place place, String airport, String flightId) {
        add(out, from, to, place, airport, null, flightId);
    }

    private static void add(List<Segment> out, Instant from, Instant to, Place place, String airport, String toward,
                            String flightId) {
        if (to.isAfter(from)) {
            out.add(new Segment(from, to, place, airport, toward, flightId));
        }
    }

    public List<Segment> segments() {
        return segments;
    }

    /** Where the shipment is at a moment. Before the start it is at the first place. */
    public Segment at(Instant when) {
        for (Segment segment : segments) {
            if (segment.contains(when)) {
                return segment;
            }
        }
        return when.isBefore(segments.getFirst().from()) ? segments.getFirst() : segments.getLast();
    }

    /** When the shipment is handed over at the destination. */
    public Instant delivered() {
        return segments.getLast().from();
    }
}
