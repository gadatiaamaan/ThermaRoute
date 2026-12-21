package com.gadatiaamaan.thermaroute.tracking;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores tracker readings, and keeps each shipment's latest reading and container estimate up to date.
 *
 * A reading sent twice is stored once, because readings are keyed by shipment and sequence number.
 */
@Component
public class ReadingWriter {

    private final JdbcClient db;
    private final ShipmentViews views;
    private final Counter stored;
    private final Counter repeated;

    public ReadingWriter(JdbcClient db, ShipmentViews views, MeterRegistry meters) {
        this.db = db;
        this.views = views;
        this.stored = Counter.builder("thermaroute.readings").tag("outcome", "stored").register(meters);
        this.repeated = Counter.builder("thermaroute.readings").tag("outcome", "repeat").register(meters);
    }

    @KafkaListener(id = "reading-writer", topics = Topics.READINGS, groupId = "thermaroute-readings", batch = "true",
            concurrency = "3")
    @Transactional
    public void receive(List<ConsumerRecord<String, byte[]>> records) {
        Map<String, List<Reading>> byShipment = new LinkedHashMap<>();
        for (var record : records) {
            Reading reading = Json.read(record.value(), Reading.class);
            byShipment.computeIfAbsent(reading.shipmentId(), k -> new ArrayList<>()).add(reading);
        }
        byShipment.forEach(this::store);
    }

    private void store(String shipmentId, List<Reading> readings) {
        int added = 0;
        for (Reading r : readings) {
            added += db.sql("""
                    insert into readings (shipment_id, read_at, sequence, temperature, outside, place, airport)
                    values (?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                    """).params(r.shipmentId(), utc(r.at()), r.sequence(), r.temperature(), r.outside(), r.place(),
                            r.airport()).update();
        }
        stored.increment(added);
        repeated.increment(readings.size() - added);
        if (added == 0) {
            return;
        }
        var container = Containers.get(readings.getFirst().container());
        Estimate estimate = views.estimate(shipmentId)
                .orElseGet(() -> new Estimate(readings.getFirst().at(), ThermalModel.packed(container)));
        List<Reading> inOrder = readings.stream().sorted(Comparator.comparing(Reading::at)).toList();
        for (Reading r : inOrder) {
            estimate = Estimator.next(estimate, r, container);
        }
        Reading latest = inOrder.getLast();
        views.latestReading(shipmentId, latest.at(), latest.temperature(), latest.outside(), latest.latitude(),
                latest.longitude(), added, estimate);
    }
}
