package com.gadatiaamaan.thermaroute.export;

import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunService;
import com.gadatiaamaan.thermaroute.shipment.ShipmentQueries;
import com.gadatiaamaan.thermaroute.thermal.Place;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Everything about a finished run, in one document, so the browser can replay it without a server. The demo
 * site plays recordings made this way.
 *
 * Readings are kept every 15 minutes and written compactly, as [minutes since the run started, inside °C,
 * outside °C, place], to keep a day of 150 shipments near a megabyte.
 */
@Service
public class RunExport {

    private final RunService runs;
    private final ShipmentQueries shipments;
    private final AlertService alerts;
    private final JdbcClient db;

    public RunExport(RunService runs, ShipmentQueries shipments, AlertService alerts, JdbcClient db) {
        this.runs = runs;
        this.shipments = shipments;
        this.alerts = alerts;
        this.db = db;
    }

    public Map<String, Object> export(long runId, int readingEvery) {
        Run run = runs.find(runId);
        long start = run.simStart().getEpochSecond() / 60;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("format", 1);
        out.put("run", run);
        out.put("places", Place.values());

        List<Map<String, Object>> list = new ArrayList<>();
        for (var summary : shipments.forRun(runId)) {
            list.add(shipments.one((String) summary.get("id")));
        }
        Map<String, Map<String, Object>> byId = new HashMap<>();
        for (var s : list) {
            s.put("trace", new ArrayList<Object[]>());
            s.put("risk", new ArrayList<Object[]>());
            byId.put((String) s.get("id"), s);
        }
        db.sql("""
                select r.shipment_id, r.read_at, r.temperature, r.outside, r.place from readings r
                join shipments s on s.id = r.shipment_id
                where s.run_id = ? and (? <= 5 or r.sequence % (? / 5) = 1)
                order by r.shipment_id, r.read_at
                """).params(runId, readingEvery, readingEvery).query(rs -> {
                    var s = byId.get(rs.getString(1));
                    @SuppressWarnings("unchecked")
                    var readings = (List<Object[]>) s.get("trace");
                    readings.add(new Object[] {rs.getTimestamp(2).toInstant().getEpochSecond() / 60 - start,
                            Math.round(rs.getDouble(3) * 10) / 10.0, Math.round(rs.getDouble(4) * 10) / 10.0,
                            Place.valueOf(rs.getString(5)).ordinal()});
                });
        db.sql("""
                select f.shipment_id, f.made_at, f.chance_ruined, f.level from forecasts f
                join shipments s on s.id = f.shipment_id where s.run_id = ? order by f.shipment_id, f.made_at
                """).param(runId).query(rs -> {
                    var s = byId.get(rs.getString(1));
                    @SuppressWarnings("unchecked")
                    var forecasts = (List<Object[]>) s.get("risk");
                    forecasts.add(new Object[] {rs.getTimestamp(2).toInstant().getEpochSecond() / 60 - start,
                            Math.round(rs.getDouble(3) * 1000) / 1000.0, rs.getString(4)});
                });
        out.put("shipments", list);
        out.put("events", db.sql("""
                select a.shipment_id, a.position, a.kind, a.happened_at, a.details::text from audit_log a
                join shipments s on s.id = a.shipment_id where s.run_id = ? order by a.happened_at, a.shipment_id, a.position
                """).param(runId).query((rs, n) -> List.of(rs.getString(1), rs.getTimestamp(4).toInstant().getEpochSecond() / 60 - start,
                        rs.getString(3), com.gadatiaamaan.thermaroute.messages.Json.read(rs.getString(5), Object.class))).list());
        out.put("alerts", alerts.forRun(runId, false));
        return out;
    }

}
