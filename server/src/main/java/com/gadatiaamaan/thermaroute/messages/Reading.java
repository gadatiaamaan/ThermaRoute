package com.gadatiaamaan.thermaroute.messages;

import java.time.Instant;

/**
 * One reading from a shipment's tracker. Trackers number their readings, so gaps and repeats can be spotted.
 *
 * @param sequence    1 for the first reading, then one more for each
 * @param at          when the tracker took the reading
 * @param temperature inside the container, °C
 * @param outside     from the tracker's outside probe, °C
 * @param place       where the shipment was, from the handler's scans
 * @param last        the tracker's final reading, sent when the shipment is handed over
 */
public record Reading(String shipmentId, long runId, String product, String container, long sequence, Instant at,
                      double temperature, double outside, String place, String airport, double latitude,
                      double longitude, boolean last) {
}
