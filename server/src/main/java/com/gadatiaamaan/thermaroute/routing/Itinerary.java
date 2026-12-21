package com.gadatiaamaan.thermaroute.routing;

import com.gadatiaamaan.thermaroute.flights.Flight;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/** One or two flights that get a shipment from one airport to another. */
public record Itinerary(List<Flight> flights) {

    public Itinerary {
        flights = List.copyOf(flights);
    }

    public Flight first() {
        return flights.getFirst();
    }

    public Flight last() {
        return flights.getLast();
    }

    public Instant scheduledDeparture() {
        return first().scheduledDeparture();
    }

    public Instant scheduledArrival() {
        return last().scheduledArrival();
    }

    public Duration scheduledLength() {
        return Duration.between(scheduledDeparture(), scheduledArrival());
    }

    /** For example "AA 2231 DFW-CLT, AA 1880 CLT-RDU". */
    public String describe() {
        return flights.stream().map(f -> f.label() + " " + f.origin() + "-" + f.destination())
                .collect(Collectors.joining(", "));
    }

    /** The airports passed through on the way, for example [CLT]. */
    public List<String> connections() {
        return flights.subList(0, flights.size() - 1).stream().map(Flight::destination).toList();
    }
}
