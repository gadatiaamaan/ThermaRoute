package com.gadatiaamaan.thermaroute.delays;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.flights.FlightBoard;
import java.time.Duration;
import java.time.Instant;

/**
 * How airports were running on a replayed day, from its real flights. Same rule as data/build.py: of the
 * departures due 90 minutes to 3 hours before the reference time, the share cancelled or 30+ minutes late.
 */
public final class RecordedAirportState implements AirportState {

    private final FlightBoard flights;
    private final DelayModel model;

    public RecordedAirportState(FlightBoard flights, DelayModel model) {
        this.flights = flights;
        this.model = model;
    }

    @Override
    public int running(String airport, Instant reference) {
        int earlier = 0;
        int bad = 0;
        for (Flight flight : flights.departing(airport, reference.minus(Duration.ofHours(3)),
                reference.minus(Duration.ofMinutes(90)))) {
            earlier++;
            if (flight.cancelled() || flight.minutesLate() >= 30) {
                bad++;
            }
        }
        return model.runningLevel(earlier, bad);
    }
}
