package com.gadatiaamaan.thermaroute.reports;

import com.gadatiaamaan.thermaroute.alerts.Alert;
import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.audit.AuditEntry;
import com.gadatiaamaan.thermaroute.audit.AuditLog;
import com.gadatiaamaan.thermaroute.audit.Verification;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.reference.Products;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Gathers the facts for a deviation report. */
@Component
public class FactGatherer {

    private final JdbcClient db;
    private final AuditLog audit;
    private final AlertService alerts;

    public FactGatherer(JdbcClient db, AuditLog audit, AlertService alerts) {
        this.db = db;
        this.audit = audit;
        this.alerts = alerts;
    }

    public Facts gather(String shipmentId) {
        Map<String, Object> shipment = db.sql("""
                select id, product, container, shipper, consignee, origin, destination, value_usd, tendered_at, due_at,
                       delivered_at, minutes_out, ruined, ruined_reason, excursions, status
                from shipments where id = ?
                """).param(shipmentId).query((rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    Product product = Products.get(rs.getString("product"));
                    row.put("id", rs.getString("id"));
                    row.put("product", product.name());
                    row.put("labelRange", product.range());
                    row.put("hardLimits", "%.0f to %.0f °C".formatted(product.hardLow(), product.hardHigh()));
                    row.put("container", Containers.get(rs.getString("container")).name());
                    row.put("shipper", rs.getString("shipper"));
                    row.put("consignee", rs.getString("consignee"));
                    row.put("from", rs.getString("origin"));
                    row.put("to", rs.getString("destination"));
                    row.put("valueUsd", rs.getLong("value_usd"));
                    row.put("handedOver", rs.getTimestamp("tendered_at").toInstant().toString());
                    row.put("due", rs.getTimestamp("due_at").toInstant().toString());
                    var delivered = rs.getTimestamp("delivered_at");
                    row.put("delivered", delivered == null ? null : delivered.toInstant().toString());
                    row.put("status", rs.getString("status"));
                    row.put("budgetMinutes", product.stability().toMinutes());
                    row.put("ruined", rs.getBoolean("ruined"));
                    row.put("ruinedReason", rs.getString("ruined_reason"));
                    return row;
                }).optional().orElseThrow(() -> new NoSuchElementException("There is no shipment " + shipmentId));

        List<AuditEntry> entries = audit.entries(shipmentId);
        List<Map<String, Object>> flights = new ArrayList<>();
        List<Map<String, Object>> excursions = new ArrayList<>();
        List<Map<String, Object>> disruptions = new ArrayList<>();
        List<Map<String, Object>> actions = new ArrayList<>();
        Map<String, Object> stability = new LinkedHashMap<>();
        Map<String, Object> outcome = new LinkedHashMap<>();
        Map<String, Map<String, Object>> openExcursions = new LinkedHashMap<>();
        for (AuditEntry e : entries) {
            Map<String, Object> d = e.details();
            String at = e.happenedAt().toString();
            switch (e.kind()) {
                case "DEPARTED" -> flights.add(row("flight", d.get("flight"), "from", d.get("from"), "to", d.get("to"),
                        "departed", at, "minutesLateLeaving", d.get("minutesLate")));
                case "ARRIVED" -> flights.stream().filter(f -> f.get("flight").equals(d.get("flight"))).reduce((a, b) -> b)
                        .ifPresent(f -> {
                            f.put("arrived", at);
                            f.put("minutesLateArriving", d.get("minutesLate"));
                        });
                case "FLIGHT_CANCELLED" -> disruptions.add(row("what", "flight cancelled", "flight", d.get("flight"),
                        "airport", d.get("from"), "at", at));
                case "CONNECTION_MISSED" -> disruptions.add(row("what", "connection missed", "flight", d.get("flight"),
                        "airport", d.get("airport"), "at", at));
                case "REBOOKED" -> disruptions.add(row("what", Boolean.TRUE.equals(d.get("stranded"))
                                ? "no flight found" : "rebooked", "by", d.get("by"), "airport", d.get("airport"),
                        "flights", flightLabels(d.get("flights")), "at", at));
                case "EXCURSION_STARTED" -> {
                    var x = row("started", at, "direction", d.get("direction"), "firstTemperature", d.get("temperature"),
                            "place", d.get("place"), "airport", d.get("airport"), "outsideTemperature", d.get("outside"));
                    excursions.add(x);
                    openExcursions.put(at, x);
                }
                case "EXCURSION_ENDED" -> {
                    var x = openExcursions.remove(String.valueOf(d.get("startedAt")));
                    if (x != null) {
                        x.put("ended", at);
                        x.put("minutes", d.get("minutes"));
                        x.put("peakTemperature", d.get("peak"));
                        x.put("stillOutAtHandover", d.get("stillOutAtHandover"));
                    }
                }
                case "STABILITY_HALF_USED" -> stability.put("halfUsedAt", at);
                case "STABILITY_USED_UP" -> stability.put("usedUpAt", at);
                case "HARD_LIMIT_CROSSED" -> stability.put("hardLimitCrossedAt", at);
                case "MONITORING_ENDED" -> {
                    outcome.put("readings", d.get("readings"));
                    outcome.put("minutesOutOfRange", d.get("minutesOut"));
                    outcome.put("excursions", d.get("excursions"));
                    outcome.put("ruined", d.get("ruined"));
                    outcome.put("readingsMissing", d.get("missing"));
                    outcome.put("repeatsDropped", d.get("repeatsDropped"));
                }
                case "DELIVERED" -> outcome.put("delivered", at);
                case "OPTION_APPLIED" -> actions.add(row("action", d.get("option"), "by", d.get("by"), "at", at,
                        "chanceRuinedBefore", d.get("chanceRuinedBefore"), "chanceRuinedAfter", d.get("chanceRuinedAfter")));
                default -> {
                }
            }
        }
        List<Map<String, Object>> alertRows = new ArrayList<>();
        for (Alert a : alerts.forShipment(shipmentId)) {
            alertRows.add(row("kind", a.kind(), "severity", a.severity(), "message", a.message(),
                    "opened", a.openedAt().toString(), "lastWith", a.role(),
                    "acknowledgedBy", a.acknowledgedBy(), "acknowledgedNote", a.acknowledgedNote(),
                    "acknowledged", a.acknowledgedAt() == null ? null : a.acknowledgedAt().toString(),
                    "resolved", a.resolvedAt() == null ? null : a.resolvedAt().toString()));
        }
        Verification check = audit.verify(shipmentId);
        Map<String, Object> trail = row("entries", check.entries(), "intact", check.intact(), "latestHash", check.headHash(),
                "problem", check.problem());
        Map<String, Object> summary = row("excursions", excursions.size(),
                "minutesOutOfRange", excursions.stream().mapToDouble(x -> x.get("minutes") instanceof Number m ? m.doubleValue() : 0).sum(),
                "flights", flights.size(), "disruptions", disruptions.size(), "alerts", alertRows.size(),
                "actions", actions.size());
        return new Facts(shipment, summary, flights, excursions, stability, disruptions, alertRows, actions, outcome, trail);
    }

    private static List<Object> flightLabels(Object flights) {
        if (!(flights instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(f -> f instanceof Map<?, ?> m ? m.get("flight") : f).map(Object.class::cast).toList();
    }

    /** A map from key, value pairs, leaving out values that are missing. */
    static Map<String, Object> row(Object... pairs) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                row.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return row;
    }
}
