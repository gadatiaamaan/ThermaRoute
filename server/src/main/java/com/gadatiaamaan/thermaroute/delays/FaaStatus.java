package com.gadatiaamaan.thermaroute.delays;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * What the FAA's National Airspace System status says about one airport.
 *
 * @param kind         what is happening
 * @param reason       why, in the FAA's words
 * @param averageDelay for a ground delay program, the average delay; for general delays, the middle of the range
 * @param maximumDelay the longest delay reported
 * @param ends         when a ground stop is expected to end, if given
 */
public record FaaStatus(String airport, Kind kind, String reason, Duration averageDelay, Duration maximumDelay,
                        Instant ends) {

    public enum Kind {
        /** Flights to the airport are held at their departure airports, by an average delay. */
        GROUND_DELAY_PROGRAM,
        /** No flights may leave for the airport until the stop ends. */
        GROUND_STOP,
        /** Departures from the airport are running late. */
        DEPARTURE_DELAYS,
        /** Arrivals at the airport are running late. */
        ARRIVAL_DELAYS,
        /** The airport is closed to all traffic. */
        CLOSED
    }

    /** Everything the FAA reported at one moment. */
    public record Report(Instant updated, List<FaaStatus> statuses) {
    }
}
