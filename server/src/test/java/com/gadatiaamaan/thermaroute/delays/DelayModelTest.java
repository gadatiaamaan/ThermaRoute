package com.gadatiaamaan.thermaroute.delays;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DelayModelTest {

    private static final ZoneId CHICAGO = ZoneId.of("America/Chicago");
    private static DelayModel model;

    @BeforeAll
    static void load() {
        model = DelayModel.load();
    }

    @Test
    void isBuiltFromAboutAMillionFlights() {
        assertThat(model.flightsMeasured()).isGreaterThan(1_000_000);
    }

    @Test
    void eveningsRunLaterThanMornings() {
        // Delays build up through the day, so a 7 pm departure is more likely to be an hour late than a 7 am one.
        Distribution morning = model.planning("ORD", "UA", Instant.parse("2024-07-10T12:00:00Z"), CHICAGO);
        Distribution evening = model.planning("ORD", "UA", Instant.parse("2024-07-11T00:00:00Z"), CHICAGO);
        assertThat(evening.chanceLate(60)).isGreaterThan(morning.chanceLate(60) * 1.5);
    }

    @Test
    void anAirportRunningBadlyAndStormsMakeDelaysLikelier() {
        Instant departure = Instant.parse("2024-07-10T21:00:00Z");
        double normal = model.sameDay("DFW", "AA", departure, CHICAGO, 0, false).chanceLate(60);
        double struggling = model.sameDay("DFW", "AA", departure, CHICAGO, 3, false).chanceLate(60);
        double stormy = model.sameDay("DFW", "AA", departure, CHICAGO, 0, true).chanceLate(60);
        assertThat(struggling).isGreaterThan(normal * 3);
        assertThat(stormy).isGreaterThan(normal);
    }

    @Test
    void unknownRunningUsesThePlanningModel() {
        Instant departure = Instant.parse("2024-07-10T21:00:00Z");
        assertThat(model.sameDay("DFW", "AA", departure, CHICAGO, -1, false))
                .isSameAs(model.planning("DFW", "AA", departure, CHICAGO));
    }

    @Test
    void anAirlineThatIsRareAtAnAirportUsesTheAirportAsAWhole() {
        Distribution rare = model.planning("IND", "ZZ", Instant.parse("2024-03-10T15:00:00Z"), ZoneId.of("America/Indiana/Indianapolis"));
        assertThat(rare.flights()).isGreaterThan(300);
    }

    @Test
    void levelsFollowTheShareOfBadDepartures() {
        assertThat(model.runningLevel(3, 0)).isEqualTo(-1);
        assertThat(model.runningLevel(20, 1)).isZero();
        assertThat(model.runningLevel(20, 2)).isEqualTo(1);
        assertThat(model.runningLevel(20, 6)).isEqualTo(2);
        assertThat(model.runningLevel(20, 10)).isEqualTo(3);
    }

    @Test
    void knowsRoutes() {
        assertThat(model.route("DFW", "ORD")).hasValueSatisfying(route -> {
            assertThat(route.flightsPerDay()).isGreaterThan(10);
            assertThat(route.miles()).isEqualTo(802);
        });
        assertThat(model.route("DFW", "DFW")).isEmpty();
    }
}
