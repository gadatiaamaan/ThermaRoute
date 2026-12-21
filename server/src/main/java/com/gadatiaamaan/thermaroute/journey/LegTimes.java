package com.gadatiaamaan.thermaroute.journey;

import java.time.Instant;

/**
 * When one flight of a trip leaves and arrives: what actually happened in the simulation, or one possible outcome
 * in a forecast.
 */
public record LegTimes(String flightId, String origin, String destination, Instant scheduledDeparture,
                       Instant departure, Instant arrival) {
}
