package com.gadatiaamaan.thermaroute.reference;

/**
 * A way of packing medicine for the trip.
 *
 * @param setpoint        for a passive box, the temperature its cold packs melt at, which it holds while they
 *                        last; for an active container, the temperature it keeps
 * @param hoursToAmbient  how quickly the inside follows the outside once nothing is holding it, as a time
 *                        constant: after this many hours, about 63% of the gap has closed
 * @param qualifiedHours  how long the packaging holds its range at a constant 30 °C outside, which is how makers
 *                        test and sell it. For an active container, how long its battery lasts at that temperature.
 * @param startMelted     share of the cold packs already melted when the box is packed. Packs are conditioned
 *                        so the box is protected against both warming and freezing.
 */
public record ContainerType(String code, String name, Kind kind, TemperatureClass temperatureClass, double setpoint,
                            double hoursToAmbient, double qualifiedHours, double startMelted) {

    public enum Kind {
        /** An insulated cover with nothing inside to hold the temperature. */
        BLANKET,
        /** An insulated box with cold packs that hold the temperature while they melt or freeze. */
        PASSIVE,
        /** A powered container that heats or cools itself while its battery lasts. */
        ACTIVE
    }

    /** The reference outside temperature packaging is qualified at. */
    public static final double REFERENCE_OUTSIDE = 30.0;

    /**
     * How much heat the cold packs can take in before they have all melted, measured in degrees of the box's
     * own temperature. It is chosen so that at 30 °C outside the packs last exactly the qualified time.
     */
    public double latentCapacity() {
        if (kind != Kind.PASSIVE) {
            return 0;
        }
        double gap = REFERENCE_OUTSIDE - setpoint;
        return gap * qualifiedHours / hoursToAmbient / (1 - startMelted);
    }
}
