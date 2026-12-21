package com.gadatiaamaan.thermaroute.delays;

import com.gadatiaamaan.thermaroute.delays.FaaStatus.Kind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How airports are running today, from the FAA's National Airspace System status.
 *
 * The FAA reports departure delays at an airport, which set how it is running, and ground delay programs and
 * ground stops at an airport, which hold flights bound for it at their departure airports. An airport the FAA
 * says nothing about is running normally.
 */
public class LiveAirportState implements AirportState {

    private static final Logger log = LoggerFactory.getLogger(LiveAirportState.class);
    private static final Duration REFRESH = Duration.ofMinutes(5);
    /** A ground stop with no end time is assumed to last this long. */
    private static final Duration UNKNOWN_STOP = Duration.ofHours(1);

    private final FaaStatusClient client;
    private final Clock clock;
    private volatile List<FaaStatus> statuses = List.of();
    private volatile Instant refreshed = Instant.EPOCH;
    private volatile boolean reachable = false;

    public LiveAirportState(FaaStatusClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    @Override
    public int running(String airport, Instant reference) {
        refreshIfOld();
        if (!reachable) {
            return -1;
        }
        int level = 0;
        for (FaaStatus status : statuses) {
            if (!status.airport().equals(airport)) {
                continue;
            }
            if (status.kind() == Kind.CLOSED) {
                return 3;
            }
            if (status.kind() == Kind.DEPARTURE_DELAYS) {
                long minutes = status.averageDelay().toMinutes();
                level = Math.max(level, minutes < 30 ? 1 : minutes < 60 ? 2 : 3);
            }
        }
        return level;
    }

    @Override
    public Duration heldFor(String destination, Instant now) {
        refreshIfOld();
        Duration held = Duration.ZERO;
        for (FaaStatus status : statuses) {
            if (!status.airport().equals(destination)) {
                continue;
            }
            Duration hold = switch (status.kind()) {
                case GROUND_DELAY_PROGRAM -> status.averageDelay();
                case GROUND_STOP -> status.ends() != null && status.ends().isAfter(now)
                        ? Duration.between(now, status.ends()) : UNKNOWN_STOP;
                default -> Duration.ZERO;
            };
            held = hold.compareTo(held) > 0 ? hold : held;
        }
        return held;
    }

    public List<FaaStatus> statuses() {
        refreshIfOld();
        return statuses;
    }

    public boolean reachable() {
        return reachable;
    }

    private void refreshIfOld() {
        Instant now = clock.instant();
        if (Duration.between(refreshed, now).compareTo(REFRESH) < 0) {
            return;
        }
        synchronized (this) {
            if (Duration.between(refreshed, now).compareTo(REFRESH) < 0) {
                return;
            }
            refreshed = now;
            try {
                statuses = client.fetch().statuses();
                reachable = true;
            } catch (RuntimeException e) {
                reachable = false;
                log.warn("Couldn't reach the FAA status service, so how airports are running is unknown: {}", e.toString());
            }
        }
    }
}
