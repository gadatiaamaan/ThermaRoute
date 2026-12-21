package com.gadatiaamaan.thermaroute.risk;

import java.time.Instant;
import java.util.List;

/**
 * What a shipment's remaining trip is likely to bring, from many possible versions of it.
 *
 * @param chanceRuined     share of versions where the medicine is ruined before delivery
 * @param chanceExcursion  share where it leaves its label range at least once more
 * @param minutesOutMedian half the versions end with at most this many minutes out of range
 * @param minutesOutHigh   9 in 10 versions end with at most this many
 * @param firstExcursion   among versions with an excursion, the middle time the first one starts
 * @param arrivalMedian    middle delivery time
 * @param arrivalLate      9 in 10 versions deliver by this time
 * @param causes           where the time out of range would be spent, largest first
 */
public record Forecast(Instant madeAt, int samples, double chanceRuined, double chanceExcursion,
                       double minutesOutMedian, double minutesOutHigh, Instant firstExcursion, Instant arrivalMedian,
                       Instant arrivalLate, RiskLevel level, List<Cause> causes) {

    /**
     * A place where time out of range would be spent.
     *
     * @param share of all the forecast's time out of range
     */
    public record Cause(String airport, String place, double share) {
    }
}
