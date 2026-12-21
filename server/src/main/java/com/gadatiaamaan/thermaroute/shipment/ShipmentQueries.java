package com.gadatiaamaan.thermaroute.shipment;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** What the dashboard shows about shipments. Never the simulation's private truth. */
@Repository
public class ShipmentQueries {

    private static final String COLUMNS = """
            s.id, s.run_id, s.number, s.product, s.container, s.shipper, s.consignee, s.origin, s.destination,
            s.value_usd, s.tracker, s.tendered_at, s.due_at, s.status, s.place, s.airport, s.flight_id, s.latitude,
            s.longitude, s.temperature, s.outside, s.read_at, s.readings, s.excursion_open, s.excursions,
            s.minutes_out, s.ruined, s.ruined_reason, s.risk_level, s.risk_chance, s.forecast_at, s.holds,
            s.delivered_at
            """;

    private final JdbcClient db;

    public ShipmentQueries(JdbcClient db) {
        this.db = db;
    }

    public List<Map<String, Object>> forRun(long runId) {
        return db.sql("select " + COLUMNS + " from shipments s where s.run_id = ? order by s.number").param(runId)
                .query(ShipmentQueries::map).list();
    }

    public Map<String, Object> one(String id) {
        Map<String, Object> shipment = db.sql("select " + COLUMNS + " from shipments s where s.id = ?").param(id)
                .query(ShipmentQueries::map).optional()
                .orElseThrow(() -> new NoSuchElementException("There is no shipment " + id));
        shipment.put("legs", db.sql("""
                select position, flight_id, carrier, number, origin, destination, scheduled_departure,
                       scheduled_arrival, departed_at, arrived_at, status, added_by
                from legs where shipment_id = ? order by position
                """).param(id).query((rs, n) -> row(rs)).list());
        return shipment;
    }

    public List<Map<String, Object>> readings(String id, int everyMinutes) {
        return db.sql("""
                select read_at, sequence, temperature, outside, place, airport from readings
                where shipment_id = ? and (? <= 5 or sequence % (? / 5) = 1)
                order by read_at
                """).params(id, everyMinutes, everyMinutes).query((rs, n) -> row(rs)).list();
    }

    public List<Map<String, Object>> forecasts(String id) {
        return db.sql("""
                select made_at, chance_ruined, chance_excursion, minutes_out_median, minutes_out_high,
                       first_excursion, arrival_median, arrival_late, level, samples
                from forecasts where shipment_id = ? order by made_at
                """).param(id).query((rs, n) -> row(rs)).list();
    }

    private static Map<String, Object> map(ResultSet rs, int n) throws SQLException {
        Map<String, Object> row = row(rs);
        var product = Products.get((String) row.get("product"));
        row.put("productName", product.name());
        row.put("range", product.range());
        row.put("low", product.low());
        row.put("high", product.high());
        row.put("budgetMinutes", product.stability().toMinutes());
        row.put("containerName", Containers.get((String) row.get("container")).name());
        return row;
    }

    /** A row as a map with camel-case keys, timestamps as instants, and arrays as lists. */
    public static Map<String, Object> row(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        var meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            Object value = rs.getObject(i);
            if (value instanceof java.sql.Timestamp ts) {
                value = ts.toInstant();
            } else if (value instanceof java.sql.Array array) {
                value = List.of((Object[]) array.getArray());
            } else if (value != null && meta.getColumnTypeName(i).startsWith("json")) {
                value = Json.read(rs.getString(i), Object.class);
            }
            row.put(camel(meta.getColumnLabel(i)), value);
        }
        return row;
    }

    static String camel(String column) {
        var out = new StringBuilder();
        boolean upper = false;
        for (char c : column.toCharArray()) {
            if (c == '_') {
                upper = true;
            } else {
                out.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return out.toString();
    }
}
