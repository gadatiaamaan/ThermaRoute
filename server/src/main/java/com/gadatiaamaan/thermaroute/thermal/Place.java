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
    DELIVERED
}
