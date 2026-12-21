package com.gadatiaamaan.thermaroute.messages;

/** Everything that can happen to a shipment. Every one is kept in its audit trail. */
public enum EventKind {
    // From the airline and the cargo handlers.
    BOOKED,
    MOVED,
    DEPARTED,
    ARRIVED,
    FLIGHT_CANCELLED,
    CONNECTION_MISSED,
    REBOOKED,
    DELIVERED,

    // From watching the tracker's readings.
    EXCURSION_STARTED,
    EXCURSION_ENDED,
    STABILITY_HALF_USED,
    STABILITY_USED_UP,
    HARD_LIMIT_CROSSED,
    READINGS_MISSING,
    MONITORING_ENDED,

    // From the forecasts.
    RISK_CHANGED,

    // Things people, or ThermaRoute's duty rules, did.
    OPTION_APPLIED,
    ALERT_OPENED,
    ALERT_ESCALATED,
    ALERT_ACKNOWLEDGED,
    ALERT_RESOLVED,
    REPORT_WRITTEN
}
