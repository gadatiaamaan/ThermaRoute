package com.gadatiaamaan.thermaroute.thermal;

import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.ContainerType.Kind;
import com.gadatiaamaan.thermaroute.reference.TemperatureClass;

/**
 * How the inside of a container changes with the temperature outside it.
 *
 * Heat flows in or out in proportion to the difference between outside and inside, divided by the container's
 * time constant (Newton's law of cooling). In a passive box that heat first goes into melting or refreezing the
 * cold packs, and the inside stays at their melting point until they are all melted or all frozen. This is the
 * enthalpy method: the box has a store of latent heat, and only once it is used up does the temperature move.
 *
 * An active container heats or cools itself to its setpoint for as long as its battery lasts, and works harder
 * the further the outside is from the setpoint. With a flat battery it is an insulated box with no cold packs.
 *
 * Every number here is in °C and hours.
 */
public final class ThermalModel {

    /** An active container's charger refills an empty battery in this many hours. */
    private static final double HOURS_TO_CHARGE = 5;

    /** Even with nothing to do, an active container's fans and controls use this share of the full rate. */
    private static final double IDLE_DRAW = 0.3;

    private ThermalModel() {
    }

    /** A container just packed and closed. */
    public static ContainerState packed(ContainerType type) {
        double start = type.kind() == Kind.BLANKET ? startOf(type.temperatureClass()) : type.setpoint();
        return new ContainerState(start, type.startMelted(), 1);
    }

    private static double startOf(TemperatureClass temperatureClass) {
        return switch (temperatureClass) {
            case REFRIGERATED -> 5;
            case ROOM -> 20;
            case FROZEN -> -20;
        };
    }

    /**
     * The state after some hours with the given temperature outside.
     *
     * @param powered whether an active container is plugged in, which keeps its battery charged
     */
    public static ContainerState step(ContainerType type, Unit unit, ContainerState state, double outside,
                                      double hours, boolean powered) {
        double timeConstant = type.hoursToAmbient() * unit.insulation();
        // Small enough steps that following the outside never overshoots.
        int steps = Math.max(1, (int) Math.ceil(hours / (timeConstant / 20)));
        double dt = hours / steps;
        ContainerState current = state;
        for (int i = 0; i < steps; i++) {
            current = switch (type.kind()) {
                case BLANKET -> new ContainerState(follow(current.temperature(), outside, dt, timeConstant), 0, 1);
                case PASSIVE -> passive(type, unit, current, outside, dt, timeConstant);
                case ACTIVE -> active(type, unit, current, outside, dt, timeConstant, powered);
            };
        }
        return current;
    }

    private static double follow(double inside, double outside, double hours, double timeConstant) {
        return outside + (inside - outside) * Math.exp(-hours / timeConstant);
    }

    private static ContainerState passive(ContainerType type, Unit unit, ContainerState state, double outside,
                                          double dt, double timeConstant) {
        double melt = type.setpoint();
        double capacity = type.latentCapacity() * unit.packs();
        double temperature = state.temperature();
        double melted = state.melted();
        // Heat arriving in this step, in degrees of the box's own temperature.
        double heat = (outside - temperature) / timeConstant * dt;

        if (heat > 0) {
            // First warm up to the melting point, then melt packs, then warm the rest of the way.
            if (temperature < melt) {
                double rise = Math.min(heat, melt - temperature);
                temperature += rise;
                heat -= rise;
            }
            if (heat > 0 && melted < 1) {
                double room = (1 - melted) * capacity;
                double used = Math.min(heat, room);
                melted += used / capacity;
                heat -= used;
            }
            temperature += heat;
        } else if (heat < 0) {
            double cold = -heat;
            if (temperature > melt) {
                double drop = Math.min(cold, temperature - melt);
                temperature -= drop;
                cold -= drop;
            }
            if (cold > 0 && melted > 0) {
                double room = melted * capacity;
                double used = Math.min(cold, room);
                melted -= used / capacity;
                cold -= used;
            }
            temperature -= cold;
        }
        return new ContainerState(temperature, Math.max(0, Math.min(1, melted)), state.battery());
    }

    private static ContainerState active(ContainerType type, Unit unit, ContainerState state, double outside,
                                         double dt, double timeConstant, boolean powered) {
        double battery = state.battery();
        if (powered) {
            battery = Math.min(1, battery + dt / HOURS_TO_CHARGE);
        } else if (battery > 0) {
            double effort = Math.abs(outside - type.setpoint()) / (ContainerType.REFERENCE_OUTSIDE - type.setpoint());
            double draw = (IDLE_DRAW + (1 - IDLE_DRAW) * effort) * dt / (type.qualifiedHours() * unit.packs());
            battery = Math.max(0, battery - draw);
        }
        if (battery > 0) {
            // The controller pulls the inside back to the setpoint within about a quarter of an hour.
            double temperature = state.temperature() + (type.setpoint() - state.temperature()) * Math.min(1, dt / 0.25);
            return new ContainerState(temperature, 0, battery);
        }
        return new ContainerState(follow(state.temperature(), outside, dt, timeConstant), 0, 0);
    }
}
