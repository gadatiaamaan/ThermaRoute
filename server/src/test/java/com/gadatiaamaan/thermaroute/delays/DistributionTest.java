package com.gadatiaamaan.thermaroute.delays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class DistributionTest {

    private static final double[] LEVELS = {0.5, 0.8, 0.9, 0.99};
    private static final Distribution SAMPLE = new Distribution(1000, 0.02, LEVELS, new double[] {0, 10, 40, 150});

    @Test
    void readsChancesBetweenTheStoredPoints() {
        assertThat(SAMPLE.chanceAtLeast(10)).isCloseTo(0.2, within(1e-9));
        assertThat(SAMPLE.chanceAtLeast(25)).isCloseTo(0.15, within(1e-9));
        assertThat(SAMPLE.chanceAtLeast(150)).isCloseTo(0.01, within(1e-9));
        assertThat(SAMPLE.chanceLate(40)).isCloseTo(0.02 + 0.98 * 0.1, within(1e-9));
    }

    @Test
    void theTailKeepsHalvingPastTheLastPoint() {
        // The last two points are 110 minutes apart, so past the last one the chance falls by a factor of e
        // every 110 / ln 2 minutes.
        double scale = 110 / Math.log(2);
        assertThat(SAMPLE.chanceAtLeast(150 + scale)).isCloseTo(0.01 / Math.E, within(1e-9));
    }

    @Test
    void minutesAtIsTheInverseOfTheChance() {
        for (double minutes : new double[] {5, 10, 33, 90, 150, 300}) {
            double share = 1 - SAMPLE.chanceAtLeast(minutes);
            assertThat(SAMPLE.minutesAt(share)).isCloseTo(minutes, within(1e-6));
        }
    }

    @Test
    void drawsMatchTheChances() {
        var random = new SplittableRandom(7);
        int cancelled = 0;
        int hourLate = 0;
        int n = 200_000;
        for (int i = 0; i < n; i++) {
            double late = SAMPLE.draw(random);
            if (late < 0) {
                cancelled++;
            } else if (late >= 60) {
                hourLate++;
            }
        }
        assertThat(cancelled / (double) n).isCloseTo(0.02, within(0.002));
        assertThat(hourLate / (double) n).isCloseTo(0.98 * SAMPLE.chanceAtLeast(60), within(0.003));
    }
}
