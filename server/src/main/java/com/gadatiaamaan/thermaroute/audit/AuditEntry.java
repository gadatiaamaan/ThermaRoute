package com.gadatiaamaan.thermaroute.audit;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEntry(int position, UUID eventId, String kind, Instant happenedAt, Map<String, Object> details,
                         String previousHash, String hash) {
}
