package com.gadatiaamaan.thermaroute.alerts;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.run.Leadership;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs on the leader: sends unanswered alerts up the chain, and notices trackers that have gone quiet.
 *
 * A tracker that sends live should be heard from every five minutes. One that keeps its readings while flying
 * is only expected to be quiet in the air, and is given the same time from landing to send what it kept.
 *
 * Silence is measured against the newest reading received from any tracker, not the clock. If readings are only
 * slow to come through, every tracker looks quiet at once, and that is a problem with the pipeline, which the
 * consumer lag metrics show, not with the trackers. Partitions are read at slightly different paces too, so a
 * tracker must also stay quiet for {@link #PIPELINE_GRACE} of real time, which matters only when a day is played
 * many times faster than it happened.
 */
@Component
public class DutyRounds {

    static final Duration SILENT_AFTER = Duration.ofMinutes(30);
    static final Duration PIPELINE_GRACE = Duration.ofSeconds(10);

    private final Leadership leadership;
    private final RunRepository runs;
    private final AlertService alerts;
    private final ShipmentViews views;
    private final JdbcClient db;
    private final Clock clock;
    /** When each tracker was first found quiet, in real time. Only the leader keeps it. */
    private final Map<String, Instant> quietSeen = new ConcurrentHashMap<>();

    public DutyRounds(Leadership leadership, RunRepository runs, AlertService alerts, ShipmentViews views, JdbcClient db,
                      Clock clock) {
        this.leadership = leadership;
        this.runs = runs;
        this.alerts = alerts;
        this.views = views;
        this.db = db;
        this.clock = clock;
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
        Instant newest = db.sql("select max(read_at) from shipments where run_id = ?").params(run.id())
                .query(OffsetDateTime.class).list().stream().filter(Objects::nonNull).findFirst()
                .map(OffsetDateTime::toInstant).orElse(now);
        Instant quietSince = (newest.isBefore(now) ? newest : now).minus(SILENT_AFTER);
        List<String> silent = db.sql("""
                select s.id from shipments s
                where s.run_id = ? and s.status <> 'DELIVERED' and s.tendered_at <= ?
                  and not (s.tracker = 'BUFFERS_IN_FLIGHT' and s.status = 'IN_FLIGHT')
                  and greatest(coalesce(s.read_at, s.tendered_at),
                               case when s.tracker = 'BUFFERS_IN_FLIGHT'
                                    then (select max(l.arrived_at) from legs l where l.shipment_id = s.id) end) <= ?
                """).params(run.id(), utc(quietSince), utc(quietSince)).query(String.class).list();
        Instant realNow = clock.instant();
        quietSeen.keySet().retainAll(silent);
        for (String id : silent) {
            Instant first = quietSeen.computeIfAbsent(id, k -> realNow);
            if (Duration.between(first, realNow).compareTo(PIPELINE_GRACE) < 0) {
                continue;
            }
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
