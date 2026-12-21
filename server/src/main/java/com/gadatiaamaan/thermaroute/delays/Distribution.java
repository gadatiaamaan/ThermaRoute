package com.gadatiaamaan.thermaroute.delays;

import java.util.random.RandomGenerator;

/**
 * How late departures in one group of flights ran in 2024: the share cancelled, and points along the spread of
 * delays for the rest. Same arithmetic as chance_late in data/build.py, which the model was tested with.
 *
 * @param flights   how many flights the group was measured from
 * @param cancelled share of flights cancelled
 * @param levels    shares of flights, for example 0.9
 * @param minutes   how late that share of flights left at most, for example 42 minutes
 */
public record Distribution(int flights, double cancelled, double[] levels, double[] minutes) {

    /** Chance the flight is cancelled or leaves at least this many minutes late. */
    public double chanceLate(double late) {
        return cancelled + (1 - cancelled) * chanceAtLeast(late);
    }

    /** Among flights that weren't cancelled, the chance of leaving at least this many minutes late. */
    public double chanceAtLeast(double late) {
        if (late <= 0) {
            return 1;
        }
        for (int i = 0; i < levels.length; i++) {
            if (minutes[i] >= late) {
                if (i == 0) {
                    return 1 - (minutes[0] > 0 ? levels[0] * late / minutes[0] : 0);
                }
                double span = minutes[i] - minutes[i - 1];
                double below = span > 0 ? levels[i - 1] + (levels[i] - levels[i - 1]) * (late - minutes[i - 1]) / span
                        : levels[i - 1];
                return 1 - below;
            }
        }
        int last = levels.length - 1;
        return (1 - levels[last]) * Math.exp(-(late - minutes[last]) / tailScale());
    }

    /** Minutes late for a share of flights: the inverse of {@link #chanceAtLeast}. */
    public double minutesAt(double share) {
        if (share <= levels[0]) {
            return minutes[0] * share / levels[0];
        }
        for (int i = 1; i < levels.length; i++) {
            if (share <= levels[i]) {
                return minutes[i - 1] + (minutes[i] - minutes[i - 1]) * (share - levels[i - 1]) / (levels[i] - levels[i - 1]);
            }
        }
        int last = levels.length - 1;
        return minutes[last] + tailScale() * Math.log((1 - levels[last]) / Math.max(1e-12, 1 - share));
    }

    /** One possible outcome: -1 for a cancellation, otherwise minutes late. */
    public double draw(RandomGenerator random) {
        if (random.nextDouble() < cancelled) {
            return -1;
        }
        return minutesAt(random.nextDouble());
    }

    /**
     * Past the last stored point, the chance keeps halving at the rate it halved between the last two points.
     * Long delays are rare but they are the ones that spoil medicine, so the tail can't just stop.
     */
    private double tailScale() {
        int last = levels.length - 1;
        return Math.max((minutes[last] - minutes[last - 1]) / Math.log(2), 1.0);
    }
}
