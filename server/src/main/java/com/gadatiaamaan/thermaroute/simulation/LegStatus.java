package com.gadatiaamaan.thermaroute.simulation;

public enum LegStatus {
    PLANNED,
    DEPARTED,
    ARRIVED,
    /** The airline cancelled the flight. */
    CANCELLED,
    /** The shipment arrived too late to make this flight. */
    MISSED,
    /** The shipment was moved to other flights before this one left. */
    REPLACED;

    /** Whether this leg is still part of the trip. */
    public boolean active() {
        return this == PLANNED || this == DEPARTED || this == ARRIVED;
    }
}
