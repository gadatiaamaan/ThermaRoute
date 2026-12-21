package com.gadatiaamaan.thermaroute.thermal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Containers;
import org.junit.jupiter.api.Test;

class ThermalModelTest {

    /** Hours until the inside first rises above a temperature, stepping a minute at a time. */
    private static double hoursUntilAbove(ContainerType type, double outside, double limit) {
        ContainerState state = ThermalModel.packed(type);
        for (int minute = 1; minute < 400 * 60; minute++) {
            state = ThermalModel.step(type, Unit.NOMINAL, state, outside, 1 / 60.0, false);
            if (state.temperature() > limit) {
                return minute / 60.0;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    @Test
    void aPassiveBoxHoldsForItsQualifiedTimeAt30Degrees() {
        // The packs run out at exactly the qualified time; after that the box warms past 8 °C within a few hours.
        assertThat(hoursUntilAbove(Containers.BOX_48, 30, 5.01)).isCloseTo(48, within(0.1));
        assertThat(hoursUntilAbove(Containers.BOX_96, 30, 5.01)).isCloseTo(96, within(0.1));
        assertThat(hoursUntilAbove(Containers.BOX_48, 30, 8)).isBetween(48.0, 52.0);
        assertThat(hoursUntilAbove(Containers.BOX_24, 30, 5.01)).isCloseTo(24, within(0.1));
    }

    @Test
    void hotterOutsideUsesThePacksFaster() {
        // Twice the temperature gap melts the packs in half the time.
        assertThat(hoursUntilAbove(Containers.BOX_48, 55, 5.01)).isCloseTo(24, within(0.1));
    }

    @Test
    void aBlanketFollowsTheOutsideWithItsTimeConstant() {
        ContainerState state = ThermalModel.packed(Containers.BLANKET);
        assertThat(state.temperature()).isEqualTo(20);
        state = ThermalModel.step(Containers.BLANKET, Unit.NOMINAL, state, 40, 1.5, false);
        // After one time constant, 63% of the 20 degree gap has closed.
        assertThat(state.temperature()).isCloseTo(20 + 20 * (1 - Math.exp(-1)), within(0.01));
    }

    @Test
    void aBlanketCanFreezeOnAColdApron() {
        ContainerState state = ThermalModel.packed(Containers.BLANKET);
        state = ThermalModel.step(Containers.BLANKET, Unit.NOMINAL, state, -25, 1, false);
        assertThat(state.temperature()).isLessThan(2);
    }

    @Test
    void coldOutsideRefreezesThePacksBeforeTheBoxCools() {
        ContainerState state = ThermalModel.packed(Containers.BOX_48);
        state = ThermalModel.step(Containers.BOX_48, Unit.NOMINAL, state, -20, 2, false);
        assertThat(state.temperature()).isEqualTo(5);
        assertThat(state.melted()).isLessThan(Containers.BOX_48.startMelted());
        // Long enough in the cold and the packs are all frozen, so the box falls below 2 °C.
        state = ThermalModel.step(Containers.BOX_48, Unit.NOMINAL, state, -20, 20, false);
        assertThat(state.melted()).isZero();
        assertThat(state.temperature()).isLessThan(2);
    }

    @Test
    void heatIsConservedWhetherSteppedInOneGoOrMany() {
        ContainerState once = ThermalModel.step(Containers.BOX_96, Unit.NOMINAL, ThermalModel.packed(Containers.BOX_96), 35, 6, false);
        ContainerState many = ThermalModel.packed(Containers.BOX_96);
        for (int i = 0; i < 360; i++) {
            many = ThermalModel.step(Containers.BOX_96, Unit.NOMINAL, many, 35, 1 / 60.0, false);
        }
        assertThat(many.melted()).isCloseTo(once.melted(), within(1e-6));
        assertThat(many.temperature()).isCloseTo(once.temperature(), within(1e-6));
    }

    @Test
    void anActiveContainerHoldsItsSetpointUntilTheBatteryRunsOut() {
        ContainerState state = ThermalModel.packed(Containers.ACTIVE);
        state = ThermalModel.step(Containers.ACTIVE, Unit.NOMINAL, state, 30, 99, false);
        assertThat(state.temperature()).isCloseTo(5, within(0.01));
        assertThat(state.battery()).isCloseTo(0.01, within(0.001));
        state = ThermalModel.step(Containers.ACTIVE, Unit.NOMINAL, state, 30, 6, false);
        assertThat(state.battery()).isZero();
        assertThat(state.temperature()).isGreaterThan(8);
    }

    @Test
    void anActiveContainerChargesWhilePluggedIn() {
        ContainerState state = new ContainerState(5, 0, 0.2);
        state = ThermalModel.step(Containers.ACTIVE, Unit.NOMINAL, state, 20, 2, true);
        assertThat(state.battery()).isCloseTo(0.6, within(1e-9));
    }

    @Test
    void aBetterPackedBoxLastsLonger() {
        ContainerState nominal = ThermalModel.step(Containers.BOX_48, Unit.NOMINAL, ThermalModel.packed(Containers.BOX_48), 30, 10, false);
        ContainerState better = ThermalModel.step(Containers.BOX_48, new Unit(1.1, 1.1), ThermalModel.packed(Containers.BOX_48), 30, 10, false);
        assertThat(better.melted()).isLessThan(nominal.melted());
    }
}
