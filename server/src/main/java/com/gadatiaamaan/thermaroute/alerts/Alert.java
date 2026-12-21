package com.gadatiaamaan.thermaroute.alerts;

import java.time.Instant;

/**
 * Something that needs a person to look at it.
 *
 * @param escalation who it is with: 1 the station agent at the airport, 2 the duty manager, 3 quality assurance
 * @param respondBy  when it goes to the next person if nobody has acknowledged it, in simulated time
 */
public record Alert(long id, String shipmentId, long runId, String kind, String severity, String status,
                    String message, String airport, Instant openedAt, int escalation, Instant respondBy,
                    String acknowledgedBy, String acknowledgedNote, Instant acknowledgedAt, Instant resolvedAt) {

    public static String role(int escalation, String airport) {
        return switch (escalation) {
            case 1 -> airport == null ? "Station agent" : "Station agent at " + airport;
            case 2 -> "Duty manager";
            default -> "Quality assurance";
        };
    }

    public String role() {
        return role(escalation, airport);
    }
}
