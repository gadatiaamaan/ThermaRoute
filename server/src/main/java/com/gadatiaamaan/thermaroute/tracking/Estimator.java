package com.gadatiaamaan.thermaroute.tracking;

import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.ContainerType.Kind;
import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.Surroundings;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import java.time.Duration;

/**
 * Keeps ThermaRoute's estimate of a container up to date from its readings.
 *
 * Between readings, it runs the heat model with the temperature the tracker's outside probe measured. Then it
 * corrects the estimate with what the reading shows: the inside temperature, and, when a passive box is clearly
 * above or below its packs' melting point, that the packs have all melted or all frozen. An active container that
 * has drifted well away from its setpoint while unplugged has run out of battery.
 */
public final class Estimator {

    /** How far from the melting point a box must be before that says something about its packs. */
    private static final double CLEAR_DRIFT = 0.6;

    private Estimator() {
    }

    public static Estimate next(Estimate estimate, Reading reading, ContainerType container) {
        if (!reading.at().isAfter(estimate.at())) {
            return estimate;
        }
        double hours = Duration.between(estimate.at(), reading.at()).toSeconds() / 3600.0;
        Place place = Place.valueOf(reading.place());
        ContainerState state = ThermalModel.step(container, Unit.NOMINAL, estimate.state(), reading.outside(), hours,
                Surroundings.powered(place));
        double melted = state.melted();
        double battery = state.battery();
        if (container.kind() == Kind.PASSIVE) {
            if (reading.temperature() > container.setpoint() + CLEAR_DRIFT) {
                melted = 1;
            } else if (reading.temperature() < container.setpoint() - CLEAR_DRIFT) {
                melted = 0;
            }
        } else if (container.kind() == Kind.ACTIVE && !Surroundings.powered(place)
                && Math.abs(reading.temperature() - container.setpoint()) > 1.5) {
            battery = 0;
        }
        return new Estimate(reading.at(), new ContainerState(reading.temperature(), melted, battery));
    }
}
