package com.gadatiaamaan.thermaroute.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Each shipment's audit trail: everything that happened to it, in order, in a hash chain.
 *
 * An entry's hash is the SHA-256 of the previous entry's hash, the entry's position, event id, kind, time, and
 * details. PostgreSQL works it out from the stored row itself, so verifying reads exactly what was hashed. If any
 * entry is changed or removed, its hash, and every hash after it, no longer matches.
 *
 * Someone able to rewrite the database could rewrite every hash too. That is why each deviation report includes
 * the trail's latest hash: a report that has been sent on pins the trail as it was.
 */
@Repository
public class AuditLog {

    /** The hash before the first entry. */
    public static final String START = "0".repeat(64);

    /** The same text for writing and checking: SQL pieces that are hashed, in order. */
    private static final String HASHED = "%s || '|' || %s || '|' || %s || '|' || %s || '|' || %s || '|' || %s::text";

    private final JdbcClient db;

    public AuditLog(JdbcClient db) {
        this.db = db;
    }

    /**
     * Adds an event to its shipment's trail, unless it is already there. Returns whether it was added.
     * Appends to one trail happen one at a time, because each locks the trail's last entry.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean append(ShipmentEvent event) {
        if (recorded(event.id())) {
            return false;
        }
        db.sql("insert into audit_heads (shipment_id, position, hash) values (?, 0, ?) on conflict do nothing")
                .params(event.shipmentId(), START).update();
        var head = db.sql("select position, hash from audit_heads where shipment_id = ? for update")
                .param(event.shipmentId())
                .query((rs, n) -> new Object[] {rs.getInt(1), rs.getString(2)}).single();
        if (recorded(event.id())) {
            return false;
        }
        int position = (int) head[0] + 1;
        String previous = (String) head[1];
        String hash = db.sql("""
                insert into audit_log (shipment_id, position, event_id, kind, happened_at, details, previous_hash, hash)
                select :shipment, :position, :id, :kind, :at, d, :previous,
                       encode(sha256(convert_to(%s, 'UTF8')), 'hex')
                from (select cast(:details as jsonb) as d) x
                returning hash
                """.formatted(HASHED.formatted(":previous", "(:position)::text", "(:id)::text", ":kind",
                        "((extract(epoch from cast(:at as timestamptz)) * 1000)::bigint)::text", "d")))
                .param("shipment", event.shipmentId())
                .param("position", position)
                .param("id", event.id())
                .param("kind", event.kind().name())
                .param("at", event.at().atOffset(ZoneOffset.UTC))
                .param("previous", previous)
                .param("details", Json.text(event.details()))
                .query(String.class).single();
        db.sql("update audit_heads set position = ?, hash = ? where shipment_id = ?")
                .params(position, hash, event.shipmentId()).update();
        return true;
    }

    public boolean recorded(UUID eventId) {
        return db.sql("select exists (select 1 from audit_log where event_id = ?)").param(eventId)
                .query(Boolean.class).single();
    }

    public List<AuditEntry> entries(String shipmentId) {
        return db.sql("""
                select position, event_id, kind, happened_at, details::text, previous_hash, hash
                from audit_log where shipment_id = ? order by position
                """).param(shipmentId)
                .query((rs, n) -> new AuditEntry(rs.getInt(1), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getTimestamp(4).toInstant(), details(rs.getString(5)), rs.getString(6), rs.getString(7)))
                .list();
    }

    /** Works out every hash again from the stored entries and checks each links to the one before. */
    public Verification verify(String shipmentId) {
        record Check(int position, String previousHash, String hash, String recomputed) {
        }
        List<Check> checks = db.sql("""
                select position, previous_hash, hash,
                       encode(sha256(convert_to(%s, 'UTF8')), 'hex')
                from audit_log where shipment_id = ? order by position
                """.formatted(HASHED.formatted("previous_hash", "position::text", "event_id::text", "kind",
                        "((extract(epoch from happened_at) * 1000)::bigint)::text", "details")))
                .param(shipmentId)
                .query((rs, n) -> new Check(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4))).list();
        String expectedPrevious = START;
        int expectedPosition = 1;
        for (Check check : checks) {
            if (check.position() != expectedPosition) {
                return new Verification(shipmentId, false, checks.size(), expectedPosition,
                        "Entry " + expectedPosition + " is missing.", null);
            }
            if (!check.previousHash().equals(expectedPrevious)) {
                return new Verification(shipmentId, false, checks.size(), check.position(),
                        "Entry " + check.position() + " doesn't follow from the entry before it.", null);
            }
            if (!check.hash().equals(check.recomputed())) {
                return new Verification(shipmentId, false, checks.size(), check.position(),
                        "Entry " + check.position() + " has been changed since it was written.", null);
            }
            expectedPrevious = check.hash();
            expectedPosition++;
        }
        String head = db.sql("select hash from audit_heads where shipment_id = ?").param(shipmentId)
                .query(String.class).optional().orElse(START);
        if (!head.equals(expectedPrevious)) {
            return new Verification(shipmentId, false, checks.size(), checks.size(),
                    "The last entry isn't the one recorded as last: entries were removed from the end.", null);
        }
        return new Verification(shipmentId, true, checks.size(), null, null, head);
    }

    private static Map<String, Object> details(String json) {
        try {
            return Json.MAPPER.readValue(json, new TypeReference<>() {
            });
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
