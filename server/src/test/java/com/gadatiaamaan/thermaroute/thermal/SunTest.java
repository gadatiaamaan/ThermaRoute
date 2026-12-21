package com.gadatiaamaan.thermaroute.thermal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SunTest {

    // Dallas/Fort Worth airport.
    private static final double LAT = 32.8968;
    private static final double LON = -97.038;

    @Test
    void middayInSummerTheSunIsHighOverDallas() {
        // Solar noon at DFW in late June is about 13:30 local daylight time, 18:30 UTC. The sun is then
        // 90 - 32.9 + 23.4 = 80.5 degrees up.
        assertThat(Sun.elevation(LAT, LON, Instant.parse("2024-06-21T18:30:00Z"))).isCloseTo(80.5, within(1.0));
    }

    @Test
    void middayInWinterTheSunIsLow() {
        assertThat(Sun.elevation(LAT, LON, Instant.parse("2024-12-21T18:20:00Z"))).isCloseTo(33.7, within(1.0));
    }

    @Test
    void atMidnightTheSunIsDown() {
        assertThat(Sun.elevation(LAT, LON, Instant.parse("2024-07-19T06:00:00Z"))).isNegative();
    }

    @Test
    void theSunOnlyHeatsBoxesInTheDay() {
        assertThat(Surroundings.sunGain(0, -5)).isZero();
        assertThat(Surroundings.sunGain(0, 90)).isCloseTo(12, within(1e-9));
        assertThat(Surroundings.sunGain(1, 90)).isCloseTo(3, within(1e-9));
    }
}
