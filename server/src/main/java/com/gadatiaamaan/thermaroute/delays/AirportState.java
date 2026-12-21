package com.gadatiaamaan.thermaroute.delays;

import java.time.Duration;
import java.time.Instant;

/**
 * What is known at a moment about how flights at airports are running.
 */
public interface AirportState {

    /**
     * How an airport's departures are running, as a level from {@link DelayModel#runningLevel}, judged from what
     * was known an hour before the reference time. -1 when unknown.
     */
    int running(String airport, Instant reference);

    /**
     * How long departures to an airport are being held by the FAA (a ground delay program or ground stop), as
     * known at the moment. Zero when there is nothing, and always zero in a replay, where the recorded delays
     * already include it.
     */
    default Duration heldFor(String destination, Instant now) {
        return Duration.ZERO;
    }
}
