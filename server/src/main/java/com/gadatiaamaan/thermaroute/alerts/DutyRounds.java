package com.gadatiaamaan.thermaroute.alerts;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.run.Leadership;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs on the leader: sends unanswered alerts up the chain, and notices trackers that have gone quiet.
 *
 * A tracker that sends live should be heard from every five minutes. One that keeps its readings while flying
 * is only expected to be quiet in the air.
 */
@Component
public class DutyRounds {

    static final Duration SILENT_AFTER = Duration.ofMinutes(30);

    private final Leadership leadership;
    private final RunRepository runs;
    private final AlertService alerts;
    private final ShipmentViews views;
    private final JdbcClient db;

    public DutyRounds(Leadership leadership, RunRepository runs, AlertService alerts, ShipmentViews views, JdbcClient db) {
        this.leadership = leadership;
        this.runs = runs;
        this.alerts = alerts;
        this.views = views;
        this.db = db;
    }

    @Scheduled(fixedDelay = 1000, initialDelay = 1500)
    public void round() {
        if (!leadership.leading()) {
            return;
        }
        Run run = runs.current().filter(Run::running).orElse(null);
        if (run == null) {
            return;
        }
        Instant now = run.simNow();
        alerts.escalate(run.id(), now, views::basics);
        watchTrackers(run, now);
    }

    void watchTrackers(Run run, Instant now) {
        Instant quietSince = now.minus(SILENT_AFTER);
        List<String> silent = db.sql("""
                select id from shipments
                where run_id = ? and status <> 'DELIVERED' and tendered_at <= ?
                  and coalesce(read_at, tendered_at) <= ?
                  and not (tracker = 'BUFFERS_IN_FLIGHT' and status = 'IN_FLIGHT')
                """).params(run.id(), utc(quietSince), utc(quietSince)).query(String.class).list();
        for (String id : silent) {
            views.basics(id).ifPresent(s -> alerts.open(s, AlertService.TRACKER_SILENT, "MEDIUM",
                    "No reading from the tracker for over 30 minutes.", s.airport(), now));
        }
        List<String> heard = db.sql("""
                select s.id from shipments s join alerts a on a.shipment_id = s.id
                where s.run_id = ? and a.kind = 'TRACKER_SILENT' and a.status <> 'RESOLVED' and s.read_at > ?
                """).params(run.id(), utc(quietSince)).query(String.class).list();
        for (String id : heard) {
            views.basics(id).ifPresent(s -> alerts.resolve(s, AlertService.TRACKER_SILENT, now, "readings resumed"));
        }
    }
}
