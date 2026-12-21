package com.gadatiaamaan.thermaroute.thermal;

import com.gadatiaamaan.thermaroute.reference.TemperatureClass;

/**
 * The temperature around a shipment in each place, from the weather at the airport.
 *
 * These are simple estimates of what is measured in practice. In flight, cargo holds are kept cool but above
 * freezing. On the ground they aren't cooled: a parked plane's hold follows the outside air, and gets warmer still
 * in the sun. General warehouses are partly conditioned, so they sit between the outside and room temperature. A
 * box in the sun on the apron gets hotter than the air, by up to about 12 °C at midday under a clear sky.
 */
public final class Surroundings {

    /** Temperature of a cargo hold in flight. Holds that carry medicine are usually set between 7 and 20 °C. */
    public static final double HOLD_IN_FLIGHT = 14;

    /** Most a box in full sun gets above the air around it. */
    private static final double MOST_SUN_GAIN = 12;

    /** A parked plane's hold gets this share of the sun's heating that a box in the open would. */
    private static final double HOLD_SHADE = 0.25;

    /** Thick cloud blocks this share of the sun's heating. */
    private static final double CLOUD_BLOCKS = 0.75;

    private Surroundings() {
    }

    /**
     * @param air           outdoor air temperature at the airport, °C
     * @param cloud         share of the sky covered, 0 to 1
     * @param sunElevation  height of the sun above the horizon, in degrees
     */
    public static double temperature(Place place, TemperatureClass product, double air, double cloud,
                                     double sunElevation) {
        return switch (place) {
            case COOL_ROOM -> product == TemperatureClass.ROOM ? 20 : 5;
            case WAREHOUSE -> 0.5 * air + 0.5 * 21;
            case RAMP -> air + sunGain(cloud, sunElevation);
            case AIRCRAFT_GROUND -> 0.85 * air + 0.15 * 18 + HOLD_SHADE * sunGain(cloud, sunElevation);
            case IN_FLIGHT -> HOLD_IN_FLIGHT;
            case DELIVERED -> product == TemperatureClass.ROOM ? 20 : 5;
        };
    }

    /** How much hotter than the air a box in the open gets. */
    public static double sunGain(double cloud, double sunElevation) {
        if (sunElevation <= 0) {
            return 0;
        }
        return MOST_SUN_GAIN * Math.sin(Math.toRadians(sunElevation)) * (1 - CLOUD_BLOCKS * cloud);
    }

    /** Whether an active container can be plugged in here. */
    public static boolean powered(Place place) {
        return place == Place.COOL_ROOM || place == Place.WAREHOUSE;
    }
}
