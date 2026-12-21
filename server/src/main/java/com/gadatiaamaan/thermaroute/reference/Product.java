package com.gadatiaamaan.thermaroute.reference;

import java.time.Duration;

/**
 * A kind of medicine and the temperatures it tolerates.
 *
 * @param low       lowest temperature on the label, in °C
 * @param high      highest temperature on the label, in °C
 * @param hardLow   below this the product is ruined at once (for most refrigerated medicine, freezing)
 * @param hardHigh  above this the product is ruined at once
 * @param stability total time the product may spend outside its label range, but inside the hard limits,
 *                  before it has to be thrown away. Manufacturers set this from stability studies.
 */
public record Product(String code, String name, TemperatureClass temperatureClass, double low, double high,
                      double hardLow, double hardHigh, Duration stability) {

    public boolean inRange(double temperature) {
        return temperature >= low && temperature <= high;
    }

    public boolean beyondHardLimits(double temperature) {
        return temperature < hardLow || temperature > hardHigh;
    }

    public String range() {
        return format(low) + " to " + format(high) + " °C";
    }

    private static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }
}
