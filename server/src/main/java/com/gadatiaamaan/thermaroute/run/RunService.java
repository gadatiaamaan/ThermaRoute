package com.gadatiaamaan.thermaroute.run;

import com.gadatiaamaan.thermaroute.config.ThermaRouteProperties;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.simulation.Leg;
import com.gadatiaamaan.thermaroute.simulation.ShipmentGenerator;
import com.gadatiaamaan.thermaroute.simulation.ShipmentStore;
import com.gadatiaamaan.thermaroute.simulation.SimShipment;
import com.gadatiaamaan.thermaroute.world.World;
import com.gadatiaamaan.thermaroute.world.Worlds;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Starts, pauses, and stops simulated days. */
@Service
public class RunService {

    /** Runs start a little before the first handover. */
    private static final Duration LEAD_IN = Duration.ofMinutes(10);
    /** A run stops at the latest this long after the last promised delivery. */
    private static final Duration RUN_ON = Duration.ofHours(12);
    /** The same seed always makes the same shipments, so runs of one day can be compared. */
    public static final long DEFAULT_SEED = 2024;

    private final RunRepository runs;
    private final ShipmentStore store;
    private final Worlds worlds;
    private final KafkaTemplate<String, Object> kafka;
    private final TransactionTemplate transaction;
    private final ThermaRouteProperties props;

    public RunService(RunRepository runs, ShipmentStore store, Worlds worlds, KafkaTemplate<String, Object> kafka,
                      TransactionTemplate transaction, ThermaRouteProperties props) {
        this.runs = runs;
        this.store = store;
        this.worlds = worlds;
        this.kafka = kafka;
        this.transaction = transaction;
        this.props = props;
    }

    /** What a new run should be. Anything left out uses the defaults. */
    public record NewRun(String scenario, String policy, Double speed, Integer shipments, Long seed) {
    }

    public Run start(NewRun request) {
        String scenario = request.scenario() == null ? worlds.scenarios().getFirst().id() : request.scenario();
        String policy = request.policy() == null ? "WATCH" : request.policy();
        if (!policy.equals("WATCH") && !policy.equals("ACT")) {
            throw new IllegalArgumentException("Policy must be WATCH or ACT");
        }
        boolean live = scenario.equals(Worlds.LIVE);
        if (!live) {
            worlds.scenario(scenario);
        }
        double speed = request.speed() == null ? (live ? 1 : props.speed()) : request.speed();
        if (speed <= 0 || speed > 5000) {
            throw new IllegalArgumentException("Speed must be above 0 and at most 5000");
        }
        int count = request.shipments() == null ? props.shipments() : request.shipments();
        if (count < 1 || count > 1000) {
            throw new IllegalArgumentException("A run can have 1 to 1,000 shipments");
        }
        long seed = request.seed() == null ? DEFAULT_SEED : request.seed();
        World world = live ? worlds.freshLive() : worlds.get(scenario);

        Run run = transaction.execute(status -> {
            runs.stopOthers();
            // The run's id is needed to name its shipments, so make the shipments with a placeholder first to find
            // the run's start and end, then for real.
            List<SimShipment> draft = ShipmentGenerator.generate(world, 0, count, seed);
            if (draft.isEmpty()) {
                throw new IllegalStateException("No flights could be found for any shipment on " + scenario);
            }
            Instant start = draft.stream().map(s -> s.tenderedAt).min(Comparator.naturalOrder()).orElseThrow().minus(LEAD_IN);
            Instant end = draft.stream().map(s -> s.dueAt).max(Comparator.naturalOrder()).orElseThrow().plus(RUN_ON);
            long id = runs.create(scenario, policy, speed, seed, draft.size(), start, end);
            List<SimShipment> shipments = ShipmentGenerator.generate(world, id, count, seed);
            store.insert(shipments);
            // The run is saved only once Kafka has every booking, so neither is ever without the other.
            List<CompletableFuture<?>> sent = shipments.stream().<CompletableFuture<?>>map(this::announce).toList();
            kafka.flush();
            try {
                CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).get(15, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new KafkaException("Kafka didn't take the bookings", e);
            }
            return runs.find(id).orElseThrow();
        });
        return run;
    }

    /** The airline's booking, the first entry in each shipment's trail. */
    private CompletableFuture<?> announce(SimShipment s) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("product", s.product.name());
        details.put("range", s.product.range());
        details.put("container", s.container.name());
        details.put("shipper", s.shipper);
        details.put("consignee", s.consignee);
        details.put("from", s.origin);
        details.put("to", s.destination);
        details.put("flights", s.legs.stream().map(Leg::label).toList());
        details.put("due", s.dueAt.toString());
        details.put("valueUsd", s.valueUsd);
        return kafka.send(Topics.EVENTS, s.id, ShipmentEvent.of(s.id, s.runId, EventKind.BOOKED, s.tenderedAt, "booked", details));
    }

    public Run pause(long id) {
        return setStatus(id, "RUNNING", "PAUSED");
    }

    public Run resume(long id) {
        return setStatus(id, "PAUSED", "RUNNING");
    }

    public Run stop(long id) {
        Run run = find(id);
        if (run.status().equals("RUNNING") || run.status().equals("PAUSED")) {
            runs.setStatus(id, "STOPPED");
        }
        return find(id);
    }

    public Run speed(long id, double speed) {
        if (speed <= 0 || speed > 5000) {
            throw new IllegalArgumentException("Speed must be above 0 and at most 5000");
        }
        find(id);
        runs.setSpeed(id, speed);
        return find(id);
    }

    private Run setStatus(long id, String from, String to) {
        Run run = find(id);
        if (!run.status().equals(from)) {
            throw new IllegalStateException("Run " + id + " is " + run.status().toLowerCase());
        }
        runs.setStatus(id, to);
        return find(id);
    }

    public Run find(long id) {
        return runs.find(id).orElseThrow(() -> new NoSuchElementException("There is no run " + id));
    }
}
