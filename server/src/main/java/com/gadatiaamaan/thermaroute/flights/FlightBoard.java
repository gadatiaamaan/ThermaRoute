package com.gadatiaamaan.thermaroute.flights;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The flights between the airports, with what happened to them. */
public interface FlightBoard {

    /** Flights from an airport scheduled to leave between two moments, earliest first. */
    List<Flight> departing(String origin, Instant from, Instant to);

    Optional<Flight> find(String id);

    /** Every flight on the board, earliest first. */
    List<Flight> all();
}
