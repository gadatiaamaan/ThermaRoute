package com.gadatiaamaan.thermaroute.messages;

/** The Kafka topics. Both are keyed by shipment id, so everything about one shipment stays in order. */
public final class Topics {

    /** Tracker readings. */
    public static final String READINGS = "thermaroute.readings";
    /** Everything that happens to shipments. */
    public static final String EVENTS = "thermaroute.events";

    private Topics() {
    }
}
