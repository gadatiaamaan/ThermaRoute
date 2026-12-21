package com.gadatiaamaan.thermaroute.journey;

import com.gadatiaamaan.thermaroute.thermal.Place;
import java.time.Instant;

/**
 * A stretch of a trip spent in one place.
 *
 * @param airport  where it is, or for a flight, where it left from
 * @param toward   for a flight, where it is going; otherwise null
 * @param flightId the flight it is on or waiting for, if any
 */
public record Segment(Instant from, Instant to, Place place, String airport, String toward, String flightId) {

    public boolean contains(Instant when) {
        return !when.isBefore(from) && when.isBefore(to);
    }
}
