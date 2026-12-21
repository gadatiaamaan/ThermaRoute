package com.gadatiaamaan.thermaroute.routing;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.flights.FlightBoard;
import com.gadatiaamaan.thermaroute.journey.Handling;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds flights from one airport to another by their schedules: nonstop, or with one connection that leaves
 * enough time to move the cargo between planes.
 *
 * It only looks at schedules and at cancellations already announced, never at how a flight will actually turn out,
 * because nobody planning a shipment can know that.
 */
public final class RouteFinder {

    /** How far ahead to look for flights. */
    public static final Duration HORIZON = Duration.ofHours(30);
    /** A connection longer than this leaves cargo waiting too long to be worth it. */
    private static final Duration LONGEST_CONNECTION = Duration.ofHours(8);

    private final FlightBoard board;

    public RouteFinder(FlightBoard board) {
        this.board = board;
    }

    /**
     * Ways to get from origin to destination leaving no earlier than {@code earliest}, earliest arrival first, at
     * most {@code limit} of them, each starting with a different flight.
     *
     * @param now    what the planner knows: cancellations announced by this moment are left out
     * @param usable which flights may be used, for example not ones the shipment was just taken off
     */
    public List<Itinerary> find(String origin, String destination, Instant earliest, Instant now, int limit,
                                Predicate<Flight> usable) {
        List<Itinerary> found = new ArrayList<>();
        Instant until = earliest.plus(HORIZON);
        for (Flight first : board.departing(origin, earliest, until)) {
            if (!ok(first, now, usable)) {
                continue;
            }
            if (first.destination().equals(destination)) {
                found.add(new Itinerary(List.of(first)));
                continue;
            }
            Instant connectFrom = first.scheduledArrival().plus(Handling.PLANNED_CONNECTION);
            Instant connectTo = first.scheduledArrival().plus(LONGEST_CONNECTION);
            for (Flight second : board.departing(first.destination(), connectFrom, connectTo)) {
                if (second.destination().equals(destination) && ok(second, now, usable)) {
                    found.add(new Itinerary(List.of(first, second)));
                }
            }
        }
        found.sort(Comparator.comparing(Itinerary::scheduledArrival)
                .thenComparing(itinerary -> itinerary.flights().size())
                .thenComparing(Itinerary::scheduledDeparture));
        List<Itinerary> result = new ArrayList<>();
        Set<String> firstFlights = new HashSet<>();
        for (Itinerary itinerary : found) {
            if (result.size() == limit) {
                break;
            }
            if (firstFlights.add(itinerary.first().id())) {
                result.add(itinerary);
            }
        }
        return result;
    }

    private static boolean ok(Flight flight, Instant now, Predicate<Flight> usable) {
        return !flight.cancellationKnownAt(now) && usable.test(flight);
    }
}
