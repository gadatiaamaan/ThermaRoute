package com.gadatiaamaan.thermaroute.risk;

import static com.gadatiaamaan.thermaroute.run.RunRepository.utc;

import com.gadatiaamaan.thermaroute.config.ThermaRouteProperties;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Kafka;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.run.Leadership;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.world.Worlds;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Forecasts every shipment on the way, again every 15 simulated minutes, and sooner after a change to its plan.
 *
 * When a shipment's risk level changes, it says so with a RISK_CHANGED event, which opens or closes its risk
 * alert. In a run with the ACT policy, a shipment that becomes at risk gets the recommended fix applied right
 * away, at most twice per shipment, so ThermaRoute can't keep moving one back and forth.
 */
@Service
public class ForecastService {

    private static final Logger log = LoggerFactory.getLogger(ForecastService.class);
    static final int MOST_AUTOMATIC_FIXES = 2;

    private final Leadership leadership;
    private final RunRepository runs;
    private final Pictures pictures;
    private final Actions actions;
    private final Worlds worlds;
    private final JdbcClient db;
    private final KafkaTemplate<String, Object> kafka;
    private final ThermaRouteProperties props;
    private final Timer timer;
    private final ForkJoinPool pool = new ForkJoinPool(Math.max(2, Runtime.getRuntime().availableProcessors()));
    private final Map<Long, OptionFinder> finders = new ConcurrentHashMap<>();
    private final Map<Long, Forecaster> forecasters = new ConcurrentHashMap<>();

    public ForecastService(Leadership leadership, RunRepository runs, Pictures pictures, Actions actions, Worlds worlds,
                           JdbcClient db, KafkaTemplate<String, Object> kafka, ThermaRouteProperties props,
                           MeterRegistry meters) {
        this.leadership = leadership;
        this.runs = runs;
        this.pictures = pictures;
        this.actions = actions;
        this.worlds = worlds;
        this.db = db;
        this.kafka = kafka;
        this.props = props;
        this.timer = Timer.builder("thermaroute.forecast").description("Time to forecast one shipment")
                .publishPercentiles(0.5, 0.95).register(meters);
    }

    public Forecaster forecaster(Run run) {
        return forecasters.computeIfAbsent(run.id(), id -> new Forecaster(worlds.get(run.scenario()), props.samples()));
    }

    public OptionFinder optionFinder(Run run) {
        return finders.computeIfAbsent(run.id(), id -> new OptionFinder(worlds.get(run.scenario()), forecaster(run)));
    }

    /** The same shipment at the same moment always gets the same forecast. */
    static long seed(String shipmentId, Instant at) {
        return shipmentId.hashCode() * 1_000_003L + at.getEpochSecond() / 60;
    }

    @Scheduled(fixedDelay = 500, initialDelay = 1000)
    public void round() {
        if (!leadership.leading()) {
            return;
        }
        Optional<Run> current = runs.current();
        if (current.isEmpty() || !current.get().running()) {
            return;
        }
        Run run = current.get();
        Instant now = run.simNow();
        List<String> due = db.sql("""
                select id from shipments
                where run_id = ? and status <> 'DELIVERED' and not ruined and tendered_at <= ?
                  and (forecast_at is null or forecast_at <= ?)
                order by forecast_at nulls first, number
                limit 200
                """).params(run.id(), utc(now), utc(now.minus(props.forecastEvery()))).query(String.class).list();
        if (due.isEmpty()) {
            return;
        }
        try {
            pool.submit(() -> due.parallelStream().forEach(id -> forecastOne(run, id, now))).get();
        } catch (Exception e) {
            log.warn("A forecast round failed: {}", e.toString());
        }
        kafka.flush();
    }

    private void forecastOne(Run run, String shipmentId, Instant now) {
        Picture picture = pictures.of(shipmentId, now).orElse(null);
        if (picture == null || picture.delivered() || picture.ruined()) {
            return;
        }
        Forecast forecast = timer.record(() -> forecaster(run).forecast(picture, now, seed(shipmentId, now)));
        save(shipmentId, forecast);
        String previous = db.sql("select risk_level from shipments where id = ?").param(shipmentId)
                .query(String.class).single();
        // A change of level is sent, and Kafka has it, before the new level is saved. Otherwise a lost message
        // would never be sent again, as the next forecast would find nothing changed.
        if (!previous.equals(forecast.level().name())) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("level", forecast.level().name());
            details.put("from", previous);
            details.put("chanceRuined", round(forecast.chanceRuined()));
            details.put("chanceExcursion", round(forecast.chanceExcursion()));
            if (!forecast.causes().isEmpty()) {
                var cause = forecast.causes().getFirst();
                details.put("cause", Place.phrase(cause.place()) + " at " + cause.airport());
            }
            details.put("arrivalMedian", String.valueOf(forecast.arrivalMedian()));
            Kafka.confirm(kafka.send(Topics.EVENTS, shipmentId, ShipmentEvent.of(shipmentId, run.id(),
                    EventKind.RISK_CHANGED, now, "risk-" + now.getEpochSecond(), details)), "the change of risk");
        }
        db.sql("""
                update shipments set risk_level = ?, risk_chance = ?, forecast_at = ?
                where id = ? and not ruined and status <> 'DELIVERED'
                """).params(forecast.level().name(), forecast.chanceRuined(), utc(now), shipmentId).update();
        if (run.acts() && forecast.level().needsAction() && !actions.waiting(shipmentId)
                && actions.appliedByThermaRoute(shipmentId) < MOST_AUTOMATIC_FIXES) {
            List<Option> options = optionFinder(run).options(picture, now, seed(shipmentId, now));
            options.stream().filter(Option::recommended).filter(o -> o.kind() != Option.Kind.KEEP).findFirst()
                    .ifPresent(o -> actions.apply(shipmentId, run.id(), o, options.getFirst().forecast().chanceRuined(),
                            "THERMAROUTE", now));
        }
    }

    private void save(String shipmentId, Forecast f) {
        db.sql("""
                insert into forecasts (shipment_id, made_at, chance_ruined, chance_excursion, minutes_out_median,
                    minutes_out_high, first_excursion, arrival_median, arrival_late, level, samples)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                """).params(shipmentId, utc(f.madeAt()), f.chanceRuined(), f.chanceExcursion(), f.minutesOutMedian(),
                        f.minutesOutHigh(), utc(f.firstExcursion()), utc(f.arrivalMedian()), utc(f.arrivalLate()),
                        f.level().name(), f.samples()).update();
    }

    static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
