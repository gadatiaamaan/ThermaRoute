package com.gadatiaamaan.thermaroute.thermal;

import java.util.random.RandomGenerator;

/**
 * How one real container differs from its specification. No two boxes are packed the same way, so the simulation
 * gives each one slightly different insulation and cold packs. ThermaRoute's own forecasts only know the
 * specification, which is what makes them imperfect in the same way real ones are.
 *
 * @param insulation multiplies how slowly the inside follows the outside
 * @param packs      multiplies how much heat the cold packs or battery can absorb
 */
public record Unit(double insulation, double packs) {

    /** A container exactly as specified. */
    public static final Unit NOMINAL = new Unit(1, 1);

    /** A real container: within about 10% of its specification. */
    public static Unit drawn(RandomGenerator random) {
        return new Unit(clamp(1 + 0.05 * random.nextGaussian()), clamp(1 + 0.05 * random.nextGaussian()));
    }

    private static double clamp(double value) {
        return Math.max(0.85, Math.min(1.15, value));
    }
}
