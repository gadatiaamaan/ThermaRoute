package com.gadatiaamaan.thermaroute.thermal;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.reference.Containers;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class ConditioningTest {

    @Test
    void boxesStartAnywhereFromBarelyToHalfMelted() {
        var random = new SplittableRandom(1);
        double least = 1;
        double most = 0;
        for (int i = 0; i < 10_000; i++) {
            double melted = Conditioning.drawn(random);
            least = Math.min(least, melted);
            most = Math.max(most, melted);
        }
        assertThat(least).isBetween(0.05, 0.06);
        assertThat(most).isBetween(0.54, 0.55);
    }

    @Test
    void aForecastDrawsThePacksStateAroundTheRatedOne() {
        var random = new SplittableRandom(2);
        var estimate = new ContainerState(5, 0.4, 0);
        double total = 0;
        for (int i = 0; i < 10_000; i++) {
            total += Conditioning.possible(Containers.BOX_24, estimate, random).melted();
        }
        // On average a box starts 30% melted, against the 20% it is rated with.
        assertThat(total / 10_000).isBetween(0.49, 0.51);
    }

    @Test
    void packsKnownToBeSpentOrFrozenAreCertain() {
        var random = new SplittableRandom(3);
        var spent = new ContainerState(9, 1, 0);
        var frozen = new ContainerState(1, 0, 0);
        assertThat(Conditioning.possible(Containers.BOX_48, spent, random)).isEqualTo(spent);
        assertThat(Conditioning.possible(Containers.BOX_48, frozen, random)).isEqualTo(frozen);
    }

    @Test
    void onlyPassiveBoxesAreUncertain() {
        var random = new SplittableRandom(4);
        var active = new ContainerState(5, 0, 80);
        assertThat(Conditioning.possible(Containers.ACTIVE, active, random)).isEqualTo(active);
    }
}
