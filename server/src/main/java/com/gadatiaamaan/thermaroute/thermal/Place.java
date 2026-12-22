package com.gadatiaamaan.thermaroute.thermal;

/** Where a shipment is during its trip, which decides what temperature surrounds it. */
public enum Place {
    /** A room kept at the medicine's own temperature, at airports that have one. */
    COOL_ROOM,
    /** A general cargo warehouse, partly climate-controlled. */
    WAREHOUSE,
    /** Outdoors on the airport apron, waiting to be loaded or after being unloaded. */
    RAMP,
    /** In the hold of a plane that is still on the ground. */
    AIRCRAFT_GROUND,
    /** In the hold during the flight. */
    IN_FLIGHT,
    /** Handed over at the destination. Monitoring has stopped. */
    DELIVERED;

    /** Where this is, as said in a sentence: "on the ramp", "in a plane on the ground". */
    public String phrase() {
        return switch (this) {
            case COOL_ROOM -> "in a cool room";
            case WAREHOUSE -> "in a warehouse";
            case RAMP -> "on the ramp";
            case AIRCRAFT_GROUND -> "in a plane on the ground";
            case IN_FLIGHT -> "in flight";
            case DELIVERED -> "delivered";
        };
    }

    /**
     * Where a shipment is, with the airport, as said in a sentence: "on the ramp at ORD". In flight, the airport is
     * the one the flight left: "on the flight from RDU".
     */
    public static String phrase(Object name, String airport) {
        if (airport == null) {
            return phrase(name);
        }
        if (name != null && name.toString().equals(IN_FLIGHT.name())) {
            return "on the flight from " + airport;
        }
        return phrase(name) + " at " + airport;
    }

    /** The phrase for a place's name, or "somewhere unknown" for none or one not known. */
    public static String phrase(Object name) {
        if (name == null) {
            return "somewhere unknown";
        }
        try {
            return valueOf(name.toString()).phrase();
        } catch (IllegalArgumentException e) {
            return "somewhere unknown";
        }
    }
}
