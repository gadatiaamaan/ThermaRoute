package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Kafka;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.run.CommandStore;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Puts a chosen option into effect, whether a person chose it or ThermaRoute's duty rules did. */
@Service
public class Actions {

    private final CommandStore commands;
    private final ShipmentViews views;
    private final KafkaTemplate<String, Object> kafka;
    private final JdbcClient db;

    public Actions(CommandStore commands, ShipmentViews views, KafkaTemplate<String, Object> kafka, JdbcClient db) {
        this.commands = commands;
        this.views = views;
        this.kafka = kafka;
        this.db = db;
    }

    /**
     * @param chanceBefore the chance of ruin if nothing were done
     * @param by           who chose it: a person's name, or THERMAROUTE
     */
    @Transactional
    public long apply(String shipmentId, long runId, Option option, double chanceBefore, String by, Instant at) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("by", by);
        body.put("option", option.id());
        long id = switch (option.kind()) {
            case KEEP -> throw new IllegalArgumentException("Keeping the plan needs nothing done");
            case HOLD -> {
                body.put("airports", option.holds());
                views.holds(shipmentId, option.holds());
                yield commands.add(shipmentId, "HOLD", body);
            }
            case REBOOK -> {
                body.put("flights", option.flights().stream().map(f -> f.get("flightId")).toList());
                yield commands.add(shipmentId, "REBOOK", body);
            }
        };
        // Forecast it again as soon as the change is in place.
        db.sql("update shipments set forecast_at = null where id = ?").param(shipmentId).update();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("option", option.title());
        details.put("kind", option.kind().name());
        details.put("by", by);
        details.put("chanceRuinedBefore", chanceBefore);
        details.put("chanceRuinedAfter", option.forecast().chanceRuined());
        details.put("command", id);
        // The command is saved only once Kafka has the record of who chose it, so the audit trail never misses it.
        Kafka.confirm(kafka.send(Topics.EVENTS, shipmentId, ShipmentEvent.of(shipmentId, runId, EventKind.OPTION_APPLIED,
                at, "command-" + id, details)), "the change");
        return id;
    }

    /** How many fixes ThermaRoute has applied to the shipment by itself. */
    public int appliedByThermaRoute(String shipmentId) {
        return db.sql("select count(*) from commands where shipment_id = ? and body->>'by' = 'THERMAROUTE'")
                .param(shipmentId).query(Integer.class).single();
    }

    public boolean waiting(String shipmentId) {
        return db.sql("select exists (select 1 from commands where shipment_id = ? and applied_at is null)")
                .param(shipmentId).query(Boolean.class).single();
    }

    public List<Map<String, Object>> history(String shipmentId) {
        return db.sql("""
                select id, kind, body::text, asked_at, applied_at, result from commands where shipment_id = ? order by id
                """).param(shipmentId).query((rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong(1));
                    row.put("kind", rs.getString(2));
                    row.put("body", com.gadatiaamaan.thermaroute.messages.Json.read(rs.getString(3), Map.class));
                    row.put("askedAt", rs.getTimestamp(4).toInstant());
                    var applied = rs.getTimestamp(5);
                    row.put("appliedAt", applied == null ? null : applied.toInstant());
                    row.put("result", rs.getString(6));
                    return row;
                }).list();
    }
}
