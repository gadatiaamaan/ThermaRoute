package com.gadatiaamaan.thermaroute.simulation;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.tracking.Estimate;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Saves and loads shipments as the simulation sees them, including their private truth. */
@Repository
public class ShipmentStore {

    private final JdbcClient db;
    private final JdbcTemplate jdbc;

    public ShipmentStore(JdbcClient db, JdbcTemplate jdbc) {
        this.db = db;
        this.jdbc = jdbc;
    }

    public void insert(Collection<SimShipment> shipments) {
        for (SimShipment s : shipments) {
            Estimate packed = new Estimate(s.tenderedAt, ThermalModel.packed(s.container));
            db.sql("""
                    insert into shipments (id, run_id, number, product, container, shipper, consignee, origin,
                        destination, value_usd, tracker, tendered_at, due_at, status, place, airport, latitude,
                        longitude, estimate)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'BOOKED', ?, ?, ?, ?, cast(? as jsonb))
                    """).params(s.id, s.runId, s.number, s.product.code(), s.container.code(), s.shipper, s.consignee,
                            s.origin, s.destination, s.valueUsd, s.tracker, utc(s.tenderedAt), utc(s.dueAt),
                            s.state.place.name(), s.state.airport, s.state.latitude, s.state.longitude,
                            Json.text(packed))
                    .update();
            db.sql("insert into world_state (shipment_id, state) values (?, cast(? as jsonb))")
                    .params(s.id, Json.text(s.state)).update();
            saveLegs(s);
            s.changed = false;
        }
    }

    /** The run's shipments, with their flights, in the order they were made. */
    public Map<String, SimShipment> load(long runId) {
        Map<String, SimShipment> shipments = new LinkedHashMap<>();
        db.sql("""
                select id, run_id, number, product, container, shipper, consignee, origin, destination, value_usd,
                       tracker, tendered_at, due_at, w.state::text
                from shipments join world_state w on w.shipment_id = id where run_id = ? order by number
                """).param(runId).query(ShipmentStore::map).list().forEach(s -> shipments.put(s.id, s));
        Map<String, List<Leg>> legs = new HashMap<>();
        db.sql("""
                select l.* from legs l join shipments s on s.id = l.shipment_id
                where s.run_id = ? order by l.shipment_id, l.position
                """).param(runId).query((rs, n) -> {
                    Leg leg = new Leg();
                    leg.position = rs.getInt("position");
                    leg.flightId = rs.getString("flight_id");
                    leg.carrier = rs.getString("carrier");
                    leg.number = rs.getString("number");
                    leg.origin = rs.getString("origin");
                    leg.destination = rs.getString("destination");
                    leg.scheduledDeparture = rs.getTimestamp("scheduled_departure").toInstant();
                    leg.scheduledArrival = rs.getTimestamp("scheduled_arrival").toInstant();
                    var departed = rs.getTimestamp("departed_at");
                    var arrived = rs.getTimestamp("arrived_at");
                    leg.departedAt = departed == null ? null : departed.toInstant();
                    leg.arrivedAt = arrived == null ? null : arrived.toInstant();
                    leg.status = LegStatus.valueOf(rs.getString("status"));
                    leg.addedBy = rs.getString("added_by");
                    leg.changed = false;
                    legs.computeIfAbsent(rs.getString("shipment_id"), k -> new java.util.ArrayList<>()).add(leg);
                    return leg;
                }).list();
        shipments.values().forEach(s -> s.legs = legs.getOrDefault(s.id, new java.util.ArrayList<>()));
        return shipments;
    }

    /** Saves the truth of every shipment that changed, and its flights, in a few batched statements. */
    public void save(Collection<SimShipment> shipments) {
        List<Object[]> states = new ArrayList<>();
        List<Object[]> legs = new ArrayList<>();
        for (SimShipment s : shipments) {
            if (!s.changed) {
                continue;
            }
            states.add(new Object[] {Json.text(s.state), s.id});
            collectLegs(s, legs);
            s.changed = false;
        }
        if (!states.isEmpty()) {
            jdbc.batchUpdate("update world_state set state = cast(? as jsonb) where shipment_id = ?", states);
        }
        writeLegs(legs);
    }

    private void saveLegs(SimShipment s) {
        List<Object[]> legs = new ArrayList<>();
        collectLegs(s, legs);
        writeLegs(legs);
    }

    private static void collectLegs(SimShipment s, List<Object[]> into) {
        for (Leg leg : s.legs) {
            if (leg.changed) {
                into.add(new Object[] {s.id, leg.position, leg.flightId, leg.carrier, leg.number, leg.origin,
                        leg.destination, utc(leg.scheduledDeparture), utc(leg.scheduledArrival), utc(leg.departedAt),
                        utc(leg.arrivedAt), leg.status.name(), leg.addedBy});
                leg.changed = false;
            }
        }
    }

    private void writeLegs(List<Object[]> legs) {
        if (legs.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                insert into legs (shipment_id, position, flight_id, carrier, number, origin, destination,
                    scheduled_departure, scheduled_arrival, departed_at, arrived_at, status, added_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (shipment_id, position) do update set departed_at = excluded.departed_at,
                    arrived_at = excluded.arrived_at, status = excluded.status
                """, legs);
    }

    private static SimShipment map(ResultSet rs, int n) throws SQLException {
        SimShipment s = new SimShipment();
        s.id = rs.getString("id");
        s.runId = rs.getLong("run_id");
        s.number = rs.getInt("number");
        s.product = Products.get(rs.getString("product"));
        s.container = Containers.get(rs.getString("container"));
        s.shipper = rs.getString("shipper");
        s.consignee = rs.getString("consignee");
        s.origin = rs.getString("origin");
        s.destination = rs.getString("destination");
        s.valueUsd = rs.getLong("value_usd");
        s.tracker = rs.getString("tracker");
        s.tenderedAt = rs.getTimestamp("tendered_at").toInstant();
        s.dueAt = rs.getTimestamp("due_at").toInstant();
        s.state = Json.read(rs.getString(14), TrueState.class);
        s.changed = false;
        return s;
    }
}
