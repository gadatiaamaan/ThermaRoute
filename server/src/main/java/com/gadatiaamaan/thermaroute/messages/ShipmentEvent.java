package com.gadatiaamaan.thermaroute.messages;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Something that happened to a shipment.
 *
 * @param id      the same every time the same thing is reported, so a repeat is recorded only once
 * @param at      when it happened, in the simulation's time
 * @param details what happened, as plain values
 */
public record ShipmentEvent(UUID id, String shipmentId, long runId, EventKind kind, Instant at,
                            Map<String, Object> details) {

    public ShipmentEvent {
        details = Map.copyOf(details);
    }

    /** An event whose id is made from what identifies it, so sending it twice can't record it twice. */
    public static ShipmentEvent of(String shipmentId, long runId, EventKind kind, Instant at, String uniquePart,
                                   Map<String, Object> details) {
        String name = shipmentId + "|" + kind + "|" + uniquePart;
        return new ShipmentEvent(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), shipmentId, runId,
                kind, at, details);
    }
}
