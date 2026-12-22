package com.gadatiaamaan.thermaroute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.gadatiaamaan.thermaroute.audit.AuditLog;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.run.RunService;
import com.gadatiaamaan.thermaroute.shipment.ShipmentQueries;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Plays a whole day, through Kafka and the database, and checks what came out. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"thermaroute.samples=60", "thermaroute.tick=100ms"})
class RunIT {

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        Containers.register(registry);
    }

    @Autowired
    RunService service;
    @Autowired
    RunRepository runs;
    @Autowired
    ShipmentQueries shipments;
    @Autowired
    AuditLog audit;
    @Autowired
    JdbcClient db;
    @Autowired
    TestRestTemplate http;

    @Test
    void playsTheCrowdStrikeDayToTheEnd() {
        Run run = service.start(new RunService.NewRun("2024-07-19", "WATCH", 4000.0, 25, 7L));
        await().atMost(Duration.ofMinutes(4)).pollInterval(Duration.ofSeconds(1))
                .until(() -> !runs.find(run.id()).orElseThrow().running());
        assertThat(runs.find(run.id()).orElseThrow().status()).isEqualTo("FINISHED");

        // Let the consumers catch up with the last messages.
        await().atMost(Duration.ofSeconds(60)).until(() -> shipments.forRun(run.id()).stream()
                .allMatch(s -> "DELIVERED".equals(s.get("status")) || stranded((String) s.get("id"))));
        List<Map<String, Object>> all = shipments.forRun(run.id());
        assertThat(all).hasSize(25);
        for (var s : all) {
            String id = (String) s.get("id");
            assertThat(audit.verify(id).intact()).as(id).isTrue();
            assertThat(((Number) s.get("readings")).intValue()).as(id).isGreaterThan(10);
        }
        // Every reading arrived exactly once, whatever was repeated on the way.
        long readings = db.sql("select count(*) from readings r join shipments s on s.id = r.shipment_id where s.run_id = ?")
                .param(run.id()).query(Long.class).single();
        long distinct = db.sql("""
                select count(distinct (r.shipment_id, r.sequence)) from readings r join shipments s on s.id = r.shipment_id
                where s.run_id = ?""").param(run.id()).query(Long.class).single();
        assertThat(readings).isEqualTo(distinct);
        // No tracker ever really goes quiet, except in flight for those that keep their readings, so any alert
        // about one would be a false alarm, even with the day played 4,000 times faster than real time.
        assertThat(db.sql("select count(*) from alerts where run_id = ? and kind = 'TRACKER_SILENT'")
                .param(run.id()).query(Long.class).single()).isZero();
        assertThat(db.sql("select count(*) from forecasts f join shipments s on s.id = f.shipment_id where s.run_id = ?")
                .param(run.id()).query(Long.class).single()).isGreaterThan(25);

        var export = http.getForObject("/api/runs/" + run.id() + "/export", Map.class);
        assertThat((List<?>) export.get("shipments")).hasSize(25);
        assertThat((List<?>) export.get("events")).isNotEmpty();
    }

    @Test
    void notices_a_changed_audit_entry() {
        Run run = service.start(new RunService.NewRun("2024-10-16", "WATCH", 4000.0, 3, 11L));
        String id = (String) shipments.forRun(run.id()).getFirst().get("id");
        await().atMost(Duration.ofSeconds(60)).until(() -> audit.entries(id).size() >= 3);
        service.stop(run.id());
        assertThat(audit.verify(id).intact()).isTrue();
        db.sql("update audit_log set details = jsonb_set(details, '{note}', '\"edited\"') where shipment_id = ? and position = 2")
                .param(id).update();
        var check = audit.verify(id);
        assertThat(check.intact()).isFalse();
        assertThat(check.brokenAt()).isEqualTo(2);
    }

    private boolean stranded(String id) {
        return db.sql("select (state->>'stranded')::boolean from world_state where shipment_id = ?").param(id)
                .query(Boolean.class).single();
    }
}
