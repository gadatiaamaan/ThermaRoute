package com.gadatiaamaan.thermaroute.alerts;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.audit.AuditLog;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews.Basics;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens, raises, escalates, acknowledges, and resolves alerts. Every change goes in the shipment's audit trail.
 *
 * A shipment has at most one open alert of each kind. An alert nobody acknowledges in time goes from the station
 * agent to the duty manager, then to quality assurance.
 */
@Service
public class AlertService {

    public static final String EXCURSION = "EXCURSION";
    public static final String STABILITY = "STABILITY";
    public static final String RUINED = "RUINED";
    public static final String RISK = "RISK";
    public static final String DISRUPTION = "DISRUPTION";
    public static final String STRANDED = "STRANDED";
    public static final String DATA_GAP = "DATA_GAP";
    public static final String TRACKER_SILENT = "TRACKER_SILENT";

    private static final String COLUMNS = """
            id, shipment_id, run_id, kind, severity, status, message, airport, opened_at, escalation, respond_by,
            acknowledged_by, acknowledged_note, acknowledged_at, resolved_at
            """;

    private final JdbcClient db;
    private final AuditLog audit;
    private final io.micrometer.core.instrument.MeterRegistry meters;

    public AlertService(JdbcClient db, AuditLog audit, io.micrometer.core.instrument.MeterRegistry meters) {
        this.db = db;
        this.audit = audit;
        this.meters = meters;
    }

    /** How long someone has to acknowledge an alert, in simulated time, before it goes further up. */
    static Duration respondWithin(String severity) {
        return switch (severity) {
            case "CRITICAL" -> Duration.ofMinutes(10);
            case "HIGH" -> Duration.ofMinutes(15);
            default -> Duration.ofMinutes(30);
        };
    }

    static int rank(String severity) {
        return switch (severity) {
            case "CRITICAL" -> 3;
            case "HIGH" -> 2;
            default -> 1;
        };
    }

    /** Opens an alert, or raises the open one of the same kind if this is more severe. */
    @Transactional
    public void open(Basics shipment, String kind, String severity, String message, String airport, Instant at) {
        Optional<Alert> existing = openAlert(shipment.id(), kind);
        if (existing.isPresent()) {
            Alert alert = existing.get();
            if (rank(severity) > rank(alert.severity())) {
                db.sql("update alerts set severity = ?, message = ?, respond_by = least(respond_by, ?) where id = ?")
                        .params(severity, message, utc(at.plus(respondWithin(severity))), alert.id()).update();
                record(alert.id(), shipment, EventKind.ALERT_OPENED, at, "raised-" + severity, Map.of(
                        "alert", alert.id(), "kind", kind, "severity", severity, "message", message, "raised", true));
            }
            return;
        }
        Long id = db.sql("""
                insert into alerts (shipment_id, run_id, kind, severity, status, message, airport, opened_at, respond_by)
                values (?, ?, ?, ?, 'OPEN', ?, ?, ?, ?)
                on conflict (shipment_id, kind) where status <> 'RESOLVED' do nothing
                returning id
                """).params(shipment.id(), shipment.runId(), kind, severity, message, airport, utc(at),
                        utc(at.plus(respondWithin(severity))))
                .query(Long.class).optional().orElse(null);
        if (id != null) {
            meters.counter("thermaroute.alerts", "kind", kind, "severity", severity).increment();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("alert", id);
            details.put("kind", kind);
            details.put("severity", severity);
            details.put("message", message);
            details.put("to", Alert.role(1, airport));
            record(id, shipment, EventKind.ALERT_OPENED, at, "opened", details);
        }
    }

    @Transactional
    public void resolve(Basics shipment, String kind, Instant at, String why) {
        List<Long> ids = db.sql("""
                update alerts set status = 'RESOLVED', resolved_at = ?
                where shipment_id = ? and kind = ? and status <> 'RESOLVED' returning id
                """).params(utc(at), shipment.id(), kind).query(Long.class).list();
        for (long id : ids) {
            record(id, shipment, EventKind.ALERT_RESOLVED, at, "resolved", Map.of("alert", id, "kind", kind, "why", why));
        }
    }

    @Transactional
    public Alert acknowledge(long id, String by, String note, Instant at, Basics shipment) {
        Alert alert = find(id);
        if (!alert.status().equals("OPEN")) {
            throw new IllegalStateException("Alert " + id + " is already " + alert.status().toLowerCase());
        }
        db.sql("""
                update alerts set status = 'ACKNOWLEDGED', acknowledged_by = ?, acknowledged_note = ?, acknowledged_at = ?
                where id = ? and status = 'OPEN'
                """).params(by, note, utc(at), id).update();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("alert", id);
        details.put("kind", alert.kind());
        details.put("by", by);
        if (note != null && !note.isBlank()) {
            details.put("note", note);
        }
        record(id, shipment, EventKind.ALERT_ACKNOWLEDGED, at, "acknowledged", details);
        return find(id);
    }

    /** Sends alerts nobody answered in time to the next person up. Returns how many moved. */
    @Transactional
    public int escalate(long runId, Instant now, java.util.function.Function<String, Optional<Basics>> shipments) {
        List<Alert> due = db.sql("select " + COLUMNS + """
                 from alerts where run_id = ? and status = 'OPEN' and escalation < 3 and respond_by <= ?
                """).params(runId, utc(now)).query(AlertService::map).list();
        for (Alert alert : due) {
            int next = alert.escalation() + 1;
            Instant respondBy = now.plus(respondWithin(alert.severity()));
            db.sql("update alerts set escalation = ?, respond_by = ? where id = ?")
                    .params(next, utc(respondBy), alert.id()).update();
            shipments.apply(alert.shipmentId()).ifPresent(shipment -> record(alert.id(), shipment,
                    EventKind.ALERT_ESCALATED, now, "escalated-" + next, Map.of("alert", alert.id(), "kind", alert.kind(),
                            "to", Alert.role(next, alert.airport()), "notAcknowledgedBy", Alert.role(alert.escalation(), alert.airport()))));
        }
        return due.size();
    }

    public Optional<Alert> openAlert(String shipmentId, String kind) {
        return db.sql("select " + COLUMNS + " from alerts where shipment_id = ? and kind = ? and status <> 'RESOLVED'")
                .params(shipmentId, kind).query(AlertService::map).optional();
    }

    public Alert find(long id) {
        return db.sql("select " + COLUMNS + " from alerts where id = ?").param(id).query(AlertService::map).optional()
                .orElseThrow(() -> new NoSuchElementException("There is no alert " + id));
    }

    public List<Alert> forRun(long runId, boolean openOnly) {
        return db.sql("select " + COLUMNS + " from alerts where run_id = ?"
                        + (openOnly ? " and status <> 'RESOLVED'" : "")
                        + " order by case severity when 'CRITICAL' then 0 when 'HIGH' then 1 else 2 end, opened_at desc")
                .param(runId).query(AlertService::map).list();
    }

    public List<Alert> forShipment(String shipmentId) {
        return db.sql("select " + COLUMNS + " from alerts where shipment_id = ? order by opened_at")
                .param(shipmentId).query(AlertService::map).list();
    }

    private void record(long alertId, Basics shipment, EventKind kind, Instant at, String unique,
                        Map<String, Object> details) {
        audit.append(ShipmentEvent.of(shipment.id(), shipment.runId(), kind, at, "alert-" + alertId + "-" + unique, details));
    }

    static Alert map(ResultSet rs, int n) throws SQLException {
        return new Alert(rs.getLong("id"), rs.getString("shipment_id"), rs.getLong("run_id"), rs.getString("kind"),
                rs.getString("severity"), rs.getString("status"), rs.getString("message"), rs.getString("airport"),
                rs.getTimestamp("opened_at").toInstant(), rs.getInt("escalation"),
                rs.getTimestamp("respond_by").toInstant(), rs.getString("acknowledged_by"),
                rs.getString("acknowledged_note"), time(rs, "acknowledged_at"), time(rs, "resolved_at"));
    }

    private static Instant time(ResultSet rs, String column) throws SQLException {
        var ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
