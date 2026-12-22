package com.gadatiaamaan.thermaroute.reports;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Kafka;
import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Writes, checks, and keeps deviation reports. */
@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    /** A report, with how it was written and checked. */
    public record Report(String shipmentId, Instant writtenAt, String writer, String body, Map<String, Object> facts,
                         Map<String, Object> checks) {
    }

    private final FactGatherer gatherer;
    private final TemplateReportWriter template;
    private final GeminiReportWriter gemini;
    private final JdbcClient db;
    private final KafkaTemplate<String, Object> kafka;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public ReportService(FactGatherer gatherer, TemplateReportWriter template, GeminiReportWriter gemini, JdbcClient db,
                         KafkaTemplate<String, Object> kafka, Clock clock, TransactionTemplate transaction) {
        this.gatherer = gatherer;
        this.template = template;
        this.gemini = gemini;
        this.db = db;
        this.kafka = kafka;
        this.clock = clock;
        this.transaction = transaction;
    }

    public Report write(String shipmentId) {
        Facts facts = gatherer.gather(shipmentId);
        Map<String, Object> checks = new LinkedHashMap<>();
        String body = null;
        String writer = template.name();
        if (gemini.available()) {
            try {
                String draft = gemini.write(facts);
                FactCheck.Result result = FactCheck.check(draft, facts);
                checks.put(gemini.name(), result);
                if (result.passed()) {
                    body = draft;
                    writer = gemini.name();
                } else {
                    log.info("The model's report for {} failed the fact check: {}", shipmentId, result.problems());
                }
            } catch (Exception e) {
                checks.put(gemini.name(), Map.of("passed", false, "problems", java.util.List.of(e.getMessage())));
            }
        }
        if (body == null) {
            body = template.write(facts);
            checks.put(template.name(), FactCheck.check(body, facts));
        }
        Instant now = clock.instant();
        Map<String, Object> factMap = Json.MAPPER.convertValue(facts, Map.class);
        String writtenBy = writer;
        String text = body;
        // The report is saved only once Kafka has the audit entry for it, so the trail always shows it was written.
        transaction.executeWithoutResult(status -> {
            db.sql("""
                    insert into reports (shipment_id, written_at, writer, body, facts, checks)
                    values (?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb))
                    on conflict (shipment_id) do update set written_at = excluded.written_at, writer = excluded.writer,
                        body = excluded.body, facts = excluded.facts, checks = excluded.checks
                    """).params(shipmentId, utc(now), writtenBy, text, Json.text(facts), Json.text(checks)).update();
            long runId = db.sql("select run_id from shipments where id = ?").param(shipmentId).query(Long.class).single();
            Instant simNow = db.sql("select sim_now from runs where id = ?").param(runId)
                    .query((rs, n) -> rs.getTimestamp(1).toInstant()).single();
            Kafka.confirm(kafka.send(Topics.EVENTS, shipmentId, ShipmentEvent.of(shipmentId, runId, EventKind.REPORT_WRITTEN,
                    simNow, "report-" + now.toEpochMilli(), Map.of("writer", writtenBy,
                            "auditHash", String.valueOf(facts.audit().get("latestHash"))))), "the report's audit entry");
        });
        return new Report(shipmentId, now, writer, body, factMap, checks);
    }

    @SuppressWarnings("unchecked")
    public Optional<Report> find(String shipmentId) {
        return db.sql("select shipment_id, written_at, writer, body, facts::text, checks::text from reports where shipment_id = ?")
                .param(shipmentId).query((rs, n) -> new Report(rs.getString(1), rs.getTimestamp(2).toInstant(),
                        rs.getString(3), rs.getString(4), Json.read(rs.getString(5), Map.class),
                        Json.read(rs.getString(6), Map.class))).optional();
    }
}
