package com.gadatiaamaan.thermaroute.tracking;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.messages.Json;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Keeps the shipments table's view columns up to date: what ThermaRoute knows from events and readings. */
@Repository
public class ShipmentViews {

    /** Facts about a shipment that alerts need. */
    public record Basics(String id, long runId, String productName, String range, String origin, String destination,
                         String airport) {
    }

    private final JdbcClient db;

    public ShipmentViews(JdbcClient db) {
        this.db = db;
    }

    public Optional<Basics> basics(String id) {
        return db.sql("select id, run_id, product, origin, destination, airport from shipments where id = ?").param(id)
                .query((rs, n) -> {
                    var product = com.gadatiaamaan.thermaroute.reference.Products.get(rs.getString("product"));
                    return new Basics(rs.getString("id"), rs.getLong("run_id"), product.name(), product.range(),
                            rs.getString("origin"), rs.getString("destination"), rs.getString("airport"));
                }).optional();
    }

    public void moved(String id, String place, String airport, String status, String flightId) {
        db.sql("""
                update shipments set place = ?, airport = coalesce(?, airport), status = ?, flight_id = ?, updated_at = now()
                where id = ?
                """).params(place, airport, status, flightId, id).update();
    }

    public void delivered(String id, Instant at) {
        db.sql("""
                update shipments set status = 'DELIVERED', place = 'DELIVERED', delivered_at = ?, flight_id = null,
                    risk_level = case when ruined then 'RUINED' else 'DELIVERED' end, updated_at = now()
                where id = ?
                """).params(utc(at), id).update();
    }

    public void excursionStarted(String id, Instant at) {
        db.sql("""
                update shipments set excursion_open = true, excursion_since = ?, excursions = excursions + 1,
                    updated_at = now()
                where id = ?
                """).params(utc(at), id).update();
    }

    /** Adds a finished excursion's minutes. Called once for each, since repeated events aren't passed on. */
    public void excursionEnded(String id, double minutes) {
        db.sql("""
                update shipments set excursion_open = false, excursion_since = null, minutes_out = minutes_out + ?,
                    updated_at = now()
                where id = ?
                """).params(minutes, id).update();
    }

    public void holds(String id, java.util.Collection<String> airports) {
        db.sql("update shipments set holds = (select array(select distinct unnest(holds || cast(? as text[])))) where id = ?")
                .params(airports.toArray(String[]::new), id).update();
    }

    public void ruined(String id, String reason) {
        db.sql("""
                update shipments set ruined = true, ruined_reason = coalesce(ruined_reason, ?), risk_level = 'RUINED',
                    risk_chance = 1, updated_at = now()
                where id = ?
                """).params(reason, id).update();
    }

    public void risk(String id, String level, double chance, Instant at) {
        db.sql("""
                update shipments set risk_level = ?, risk_chance = ?, forecast_at = ?, updated_at = now()
                where id = ? and not ruined and status <> 'DELIVERED'
                """).params(level, chance, utc(at), id).update();
    }

    public void forecastMade(String id, Instant at) {
        db.sql("update shipments set forecast_at = ? where id = ?").params(utc(at), id).update();
    }

    public Optional<Estimate> estimate(String id) {
        return db.sql("select estimate::text from shipments where id = ?").param(id).query(String.class).optional()
                .filter(text -> text != null).map(text -> Json.read(text, Estimate.class));
    }

    /** The latest reading, when it is newer than the one already shown. */
    public void latestReading(String id, Instant at, double temperature, double outside, double latitude,
                              double longitude, int added, Estimate estimate) {
        db.sql("""
                update shipments set
                    temperature = case when read_at is null or read_at < :at then :temperature else temperature end,
                    outside     = case when read_at is null or read_at < :at then :outside else outside end,
                    latitude    = case when read_at is null or read_at < :at then :latitude else latitude end,
                    longitude   = case when read_at is null or read_at < :at then :longitude else longitude end,
                    read_at     = greatest(read_at, :at),
                    readings    = readings + :added,
                    estimate    = cast(:estimate as jsonb),
                    updated_at  = now()
                where id = :id
                """).param("at", utc(at)).param("temperature", temperature).param("outside", outside)
                .param("latitude", latitude).param("longitude", longitude).param("added", added)
                .param("estimate", Json.text(estimate)).param("id", id).update();
    }
}
