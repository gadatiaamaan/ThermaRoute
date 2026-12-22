package com.gadatiaamaan.thermaroute.tracking;

import static com.gadatiaamaan.thermaroute.alerts.AlertService.DATA_GAP;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.DISRUPTION;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.EXCURSION;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.RISK;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.RUINED;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.STABILITY;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.STRANDED;
import static com.gadatiaamaan.thermaroute.alerts.AlertService.TRACKER_SILENT;

import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.audit.AuditLog;
import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews.Basics;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Records every event in its shipment's audit trail, and acts on it: updates what the dashboard shows, and opens
 * or closes alerts.
 *
 * Each event is handled in its own transaction. An event already in the trail is skipped entirely, so the same
 * event read twice, after a crash or a rebalance, changes nothing the second time.
 */
@Component
public class EventRecorder {

    private final AuditLog audit;
    private final ShipmentViews views;
    private final AlertService alerts;
    private final TransactionTemplate transaction;
    private final MeterRegistry meters;

    public EventRecorder(AuditLog audit, ShipmentViews views, AlertService alerts, TransactionTemplate transaction,
                         MeterRegistry meters) {
        this.audit = audit;
        this.views = views;
        this.alerts = alerts;
        this.transaction = transaction;
        this.meters = meters;
    }

    @KafkaListener(id = "event-recorder", topics = Topics.EVENTS, groupId = "thermaroute-events", batch = "true",
            concurrency = "3")
    public void receive(List<ConsumerRecord<String, byte[]>> records) {
        for (var record : records) {
            record(Json.read(record.value(), ShipmentEvent.class));
        }
    }

    /** Returns whether the event was new. */
    public boolean record(ShipmentEvent event) {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            Basics shipment = views.basics(event.shipmentId()).orElse(null);
            if (shipment == null) {
                // From a run that has since been deleted.
                return false;
            }
            if (!audit.append(event)) {
                meters.counter("thermaroute.events", "kind", event.kind().name(), "outcome", "repeat").increment();
                return false;
            }
            meters.counter("thermaroute.events", "kind", event.kind().name(), "outcome", "recorded").increment();
            act(shipment, event);
            return true;
        }));
    }

    private void act(Basics s, ShipmentEvent e) {
        Map<String, Object> d = e.details();
        String airport = text(d, "airport");
        switch (e.kind()) {
            case BOOKED -> {
            }
            case MOVED -> views.moved(s.id(), text(d, "place"), airport, "AT_AIRPORT", null);
            case DEPARTED -> views.moved(s.id(), "IN_FLIGHT", null, "IN_FLIGHT", text(d, "flightId"));
            case ARRIVED -> views.moved(s.id(), "AIRCRAFT_GROUND", airport, "AT_AIRPORT", null);
            case FLIGHT_CANCELLED -> alerts.open(s, DISRUPTION, "MEDIUM",
                    text(d, "flight") + " from " + text(d, "from") + " was cancelled. The airline is rebooking it.",
                    text(d, "from"), e.at());
            case CONNECTION_MISSED -> alerts.open(s, DISRUPTION, "MEDIUM",
                    "Missed the connection to " + text(d, "flight") + " at " + airport + ". The airline is rebooking it.",
                    airport, e.at());
            case REBOOKED -> {
                if (Boolean.TRUE.equals(d.get("stranded"))) {
                    alerts.open(s, STRANDED, "CRITICAL", "No flight to " + s.destination() + " from " + airport
                            + " in the next 30 hours. It needs a truck or a new plan.", airport, e.at());
                } else {
                    alerts.resolve(s, DISRUPTION, e.at(), "rebooked by " + text(d, "by").toLowerCase());
                }
            }
            case DELIVERED -> {
                views.delivered(s.id(), e.at());
                for (String kind : List.of(EXCURSION, STABILITY, RISK, DISRUPTION, STRANDED, DATA_GAP, TRACKER_SILENT)) {
                    alerts.resolve(s, kind, e.at(), "delivered");
                }
            }
            case EXCURSION_STARTED -> {
                views.excursionStarted(s.id(), e.at());
                alerts.open(s, EXCURSION, "HIGH", "%s at %.1f °C, outside %s, %s.".formatted(s.productName(),
                        number(d, "temperature"), s.range(), where(d)), airport, e.at());
            }
            case EXCURSION_ENDED -> {
                views.excursionEnded(s.id(), number(d, "minutes"));
                alerts.resolve(s, EXCURSION, e.at(), "back in range after %.0f minutes".formatted(number(d, "minutes")));
            }
            case STABILITY_HALF_USED -> alerts.open(s, STABILITY, "HIGH",
                    "%s: half the time allowed out of range is used, %.0f of %.0f minutes.".formatted(s.productName(),
                            number(d, "minutesOut"), number(d, "budgetMinutes")), s.airport(), e.at());
            case STABILITY_USED_UP -> ruined(s, e, "Spent %.0f minutes out of range, more than the %.0f allowed."
                    .formatted(number(d, "minutesOut"), number(d, "budgetMinutes")));
            case HARD_LIMIT_CROSSED -> ruined(s, e, "Reached %.1f °C, %s its %.0f °C limit."
                    .formatted(number(d, "temperature"), number(d, "temperature") < number(d, "limit") ? "below" : "above",
                            number(d, "limit")));
            case READINGS_MISSING -> alerts.open(s, DATA_GAP, "MEDIUM",
                    (number(d, "count") == 1 ? "A reading never arrived, so its temperature is unknown."
                            : "%.0f readings never arrived, so their temperatures are unknown.".formatted(number(d, "count"))),
                    s.airport(), e.at());
            case MONITORING_ENDED -> {
            }
            case RISK_CHANGED -> risk(s, e);
            case OPTION_APPLIED, ALERT_OPENED, ALERT_ESCALATED, ALERT_ACKNOWLEDGED, ALERT_RESOLVED, REPORT_WRITTEN -> {
            }
        }
    }

    private void ruined(Basics s, ShipmentEvent e, String reason) {
        views.ruined(s.id(), reason);
        alerts.open(s, RUINED, "CRITICAL", s.productName() + " can no longer be used. " + reason
                + " Quality assurance must decide what happens to it.", s.airport(), e.at());
        alerts.resolve(s, STABILITY, e.at(), "ruined");
        alerts.resolve(s, RISK, e.at(), "ruined");
    }

    private void risk(Basics s, ShipmentEvent e) {
        String level = text(e.details(), "level");
        double chance = number(e.details(), "chanceRuined");
        String message = "%s: %.0f%% chance of being ruined before delivery%s.".formatted(s.productName(), chance * 100,
                e.details().containsKey("cause") ? ", mostly from time " + e.details().get("cause") : "");
        switch (level) {
            case "CRITICAL" -> alerts.open(s, RISK, "CRITICAL", message, s.airport(), e.at());
            case "AT_RISK" -> alerts.open(s, RISK, "HIGH", message, s.airport(), e.at());
            case "OK", "WATCH" -> alerts.resolve(s, RISK, e.at(), "risk fell to " + level.toLowerCase());
            default -> {
            }
        }
    }

    private static String where(Map<String, Object> d) {
        String place = text(d, "place");
        String airport = text(d, "airport");
        String said = Place.phrase(place);
        return airport == null ? said : said + " at " + airport;
    }

    static String text(Map<String, Object> d, String key) {
        Object value = d.get(key);
        return value == null ? null : value.toString();
    }

    static double number(Map<String, Object> d, String key) {
        Object value = d.get(key);
        return value instanceof Number n ? n.doubleValue() : Double.NaN;
    }
}
