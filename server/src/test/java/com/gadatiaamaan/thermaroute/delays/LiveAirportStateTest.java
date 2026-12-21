package com.gadatiaamaan.thermaroute.delays;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.delays.FaaStatus.Kind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class LiveAirportStateTest {

    private static final Instant NOW = Instant.parse("2024-07-19T12:00:00Z");

    private static LiveAirportState state(List<FaaStatus> statuses) {
        var client = new FaaStatusClient("http://localhost:1", Duration.ofSeconds(1)) {
            @Override
            public FaaStatus.Report fetch() {
                return new FaaStatus.Report(NOW, statuses);
            }
        };
        return new LiveAirportState(client, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void anAirportTheFaaDoesNotMentionIsRunningNormally() {
        assertThat(state(List.of()).running("IND", NOW)).isZero();
    }

    @Test
    void departureDelaysSetHowAnAirportIsRunning() {
        var dfw = new FaaStatus("DFW", Kind.DEPARTURE_DELAYS, "", Duration.ofMinutes(50), Duration.ofMinutes(60), null);
        assertThat(state(List.of(dfw)).running("DFW", NOW)).isEqualTo(2);
    }

    @Test
    void groundDelayProgramsAndStopsHoldFlightsBoundThere() {
        var sfo = new FaaStatus("SFO", Kind.GROUND_DELAY_PROGRAM, "", Duration.ofMinutes(80), Duration.ofMinutes(157), null);
        var atl = new FaaStatus("ATL", Kind.GROUND_STOP, "", Duration.ZERO, Duration.ZERO, NOW.plus(Duration.ofMinutes(45)));
        LiveAirportState state = state(List.of(sfo, atl));
        assertThat(state.heldFor("SFO", NOW)).isEqualTo(Duration.ofMinutes(80));
        assertThat(state.heldFor("ATL", NOW)).isEqualTo(Duration.ofMinutes(45));
        assertThat(state.heldFor("ORD", NOW)).isZero();
    }

    @Test
    void whenTheFaaCannotBeReachedRunningIsUnknown() {
        var client = new FaaStatusClient("http://localhost:1", Duration.ofSeconds(1)) {
            @Override
            public FaaStatus.Report fetch() {
                throw new IllegalStateException("down");
            }
        };
        assertThat(new LiveAirportState(client, Clock.fixed(NOW, ZoneOffset.UTC)).running("DFW", NOW)).isEqualTo(-1);
    }
}
