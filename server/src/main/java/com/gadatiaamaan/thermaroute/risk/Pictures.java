package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.risk.Picture.KnownLeg;
import com.gadatiaamaan.thermaroute.simulation.LegStatus;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.tracking.Estimate;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Builds what ThermaRoute knows about a shipment from its own tables: the airline's bookings, what events said,
 * and the estimate from the tracker's readings. Never the simulation's private truth.
 */
@Repository
public class Pictures {

    private final JdbcClient db;

    public Pictures(JdbcClient db) {
        this.db = db;
    }

    public Optional<Picture> of(String shipmentId, Instant now) {
        Optional<Picture> base = db.sql("""
                select id, product, container, tendered_at, origin, destination, holds, estimate::text, minutes_out,
                       excursion_open, excursion_since, ruined, status, place, airport
                from shipments where id = ?
                """).param(shipmentId).query((rs, n) -> map(rs, now)).optional();
        return base.map(p -> p.withLegs(legs(shipmentId)));
    }

    private List<KnownLeg> legs(String shipmentId) {
        return db.sql("""
                select flight_id, origin, destination, scheduled_departure, scheduled_arrival, status, departed_at,
                       arrived_at
                from legs where shipment_id = ? order by position
                """).param(shipmentId).query((rs, n) -> new KnownLeg(rs.getString(1), rs.getString(2), rs.getString(3),
                        time(rs, 4), time(rs, 5), LegStatus.valueOf(rs.getString(6)), time(rs, 7), time(rs, 8)))
                .list();
    }

    private static Picture map(ResultSet rs, Instant now) throws SQLException {
        var product = Products.get(rs.getString("product"));
        var container = Containers.get(rs.getString("container"));
        Instant tendered = rs.getTimestamp("tendered_at").toInstant();
        String text = rs.getString("estimate");
        Estimate estimate = text == null ? new Estimate(tendered, ThermalModel.packed(container))
                : Json.read(text, Estimate.class);
        double minutesOut = rs.getDouble("minutes_out");
        var since = rs.getTimestamp("excursion_since");
        if (rs.getBoolean("excursion_open") && since != null && now.isAfter(since.toInstant())) {
            minutesOut += Duration.between(since.toInstant(), now).toSeconds() / 60.0;
        }
        Array holds = rs.getArray("holds");
        Set<String> held = holds == null ? Set.of() : Set.of((String[]) holds.getArray());
        return new Picture(rs.getString("id"), product, container, tendered, rs.getString("origin"),
                rs.getString("destination"), List.of(), held, estimate.state(), estimate.at(), minutesOut,
                rs.getBoolean("ruined"), rs.getString("status").equals("DELIVERED"), Place.valueOf(rs.getString("place")),
                rs.getString("airport"));
    }

    private static Instant time(ResultSet rs, int column) throws SQLException {
        var ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
