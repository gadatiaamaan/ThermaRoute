package com.gadatiaamaan.thermaroute.audit;

/**
 * Whether a shipment's audit trail is as it was written.
 *
 * @param brokenAt the first entry that doesn't match, or null when all do
 * @param headHash the hash of the last entry, which stands for the whole trail
 */
public record Verification(String shipmentId, boolean intact, int entries, Integer brokenAt, String problem,
                           String headHash) {
}
