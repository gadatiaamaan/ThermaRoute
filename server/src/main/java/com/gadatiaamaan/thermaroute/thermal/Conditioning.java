package com.gadatiaamaan.thermaroute.thermal;

import com.gadatiaamaan.thermaroute.reference.ContainerType;
import java.util.random.RandomGenerator;

/**
 * How ready a passive box's cold packs are when it is handed over. Boxes are rated with their packs 20% melted, but
 * in practice packs are sometimes conditioned too briefly, or the packed box waits on a warm dock before pickup.
 * Nothing shows it from outside: the inside stays at the packs' melting point until the last of them melts.
 *
 * The simulation draws each box's state from this spread. ThermaRoute's forecasts know the spread but not the box,
 * so they play out each trip with a state drawn from it, until readings show the packs are spent.
 */
public final class Conditioning {

    static final double LEAST_MELTED = 0.05;
    static final double MOST_MELTED = 0.55;

    private Conditioning() {
    }

    /** The share of a box's packs already melted when it is handed over. */
    public static double drawn(RandomGenerator random) {
        return LEAST_MELTED + random.nextDouble() * (MOST_MELTED - LEAST_MELTED);
    }

    /**
     * A possible true state of a box, given the state worked out as if it had been packed as rated. Only passive
     * boxes whose packs are neither known to be spent nor known to be frozen are uncertain.
     */
    public static ContainerState possible(ContainerType type, ContainerState estimate, RandomGenerator random) {
        if (type.kind() != ContainerType.Kind.PASSIVE || estimate.melted() <= 0 || estimate.melted() >= 1) {
            return estimate;
        }
        double melted = Math.max(0, Math.min(1, estimate.melted() + drawn(random) - type.startMelted()));
        return new ContainerState(estimate.temperature(), melted, estimate.battery());
    }
}
