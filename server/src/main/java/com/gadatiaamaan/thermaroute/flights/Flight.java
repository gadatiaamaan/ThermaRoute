package com.gadatiaamaan.thermaroute.flights;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * One flight, with what actually happened to it.
 *
 * @param departure when it actually left, or null if it was cancelled
 * @param arrival   when it actually arrived, or null if it was cancelled or diverted elsewhere
 */
public record Flight(String carrier, String number, String origin, String destination, Instant scheduledDeparture,
                     Instant scheduledArrival, Instant departure, Instant arrival, boolean cancelled, boolean diverted) {

    /** A cancellation is announced this long before the flight was due to leave, if not earlier. */
    public static final Duration CANCELLATION_NOTICE = Duration.ofHours(2);

    private static final DateTimeFormatter ID_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm").withZone(ZoneOffset.UTC);

    /** Unique among all flights: the same flight number can fly several routes in a day. */
    public String id() {
        return carrier + number + "-" + origin + destination + "-" + ID_TIME.format(scheduledDeparture);
    }

    /** The flight number as passengers see it, for example AA 2231. */
    public String label() {
        return carrier + " " + number;
    }

    public Duration scheduledLength() {
        return Duration.between(scheduledDeparture, scheduledArrival);
    }

    /** Minutes it left late, or 0 if it left early or on time. */
    public long minutesLate() {
        if (departure == null) {
            return 0;
        }
        return Math.max(0, Duration.between(scheduledDeparture, departure).toMinutes());
    }

    /** Whether the airline had announced the cancellation by this moment. */
    public boolean cancellationKnownAt(Instant now) {
        return cancelled && !now.isBefore(scheduledDeparture.minus(CANCELLATION_NOTICE));
    }

    /**
     * The flight as it looked at a moment: what had happened by then, and only the schedule for the rest. Forecasts
     * are given this, so they can never see the future.
     */
    public Flight asKnownAt(Instant now) {
        boolean left = departure != null && !departure.isAfter(now);
        boolean landed = left && arrival != null && !arrival.isAfter(now);
        boolean cancelKnown = cancellationKnownAt(now);
        return new Flight(carrier, number, origin, destination, scheduledDeparture, scheduledArrival,
                left ? departure : null, landed ? arrival : null, cancelKnown, landed && diverted);
    }
}
