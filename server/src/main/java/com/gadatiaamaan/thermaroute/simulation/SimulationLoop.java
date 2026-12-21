package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.gadatiaamaan.thermaroute.routing.Itinerary;
import com.gadatiaamaan.thermaroute.run.Command;
import com.gadatiaamaan.thermaroute.run.CommandStore;
import com.gadatiaamaan.thermaroute.run.Leadership;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.world.World;
import com.gadatiaamaan.thermaroute.world.Worlds;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drives the simulation on the leader server. Each tick it moves the simulated clock on, applies changes asked for
 * through the API, steps every shipment, sends what trackers and airlines report to Kafka, and saves the state.
 *
 * Messages are sent before the state is saved. If saving fails, the next tick starts again from the last saved
 * state and sends the same messages again, with the same ids and sequence numbers, so nothing downstream counts
 * them twice.
 */
@Component
public class SimulationLoop {

    private static final Logger log = LoggerFactory.getLogger(SimulationLoop.class);
    /** After a pause or a slow tick, the clock never jumps more than this much real time at once. */
    private static final double MOST_SECONDS_PER_TICK = 1.0;
    /** Shipments are moved to other flights only if the first one leaves at least this much later. */
    private static final Duration REBOOK_NOTICE = Duration.ofMinutes(45);

    private final Leadership leadership;
    private final RunRepository runs;
    private final ShipmentStore store;
    private final CommandStore commands;
    private final Worlds worlds;
    private final KafkaTemplate<String, Object> kafka;
    private final TransactionTemplate transaction;
    private final Clock clock;

    private final io.micrometer.core.instrument.Counter simulatedMinutes;
    private Loaded loaded;
    private Instant lastTick;

    private record Loaded(long runId, World world, Simulator simulator, Map<String, SimShipment> shipments) {
    }

    public SimulationLoop(Leadership leadership, RunRepository runs, ShipmentStore store, CommandStore commands,
                          Worlds worlds, KafkaTemplate<String, Object> kafka, TransactionTemplate transaction, Clock clock,
                          io.micrometer.core.instrument.MeterRegistry meters) {
        this.simulatedMinutes = io.micrometer.core.instrument.Counter.builder("thermaroute.simulated.minutes")
                .description("Simulated time played").register(meters);
        this.leadership = leadership;
        this.runs = runs;
        this.store = store;
        this.commands = commands;
        this.worlds = worlds;
        this.kafka = kafka;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${thermaroute.tick}")
    public synchronized void tick() {
        if (!leadership.leading()) {
            loaded = null;
            lastTick = null;
            return;
        }
        Run run = runs.current().orElse(null);
        if (run == null || !run.running()) {
            lastTick = null;
            return;
        }
        try {
            step(run);
        } catch (RuntimeException e) {
            log.warn("A simulation step failed, so it starts again from the last saved state: {}", e.toString());
            loaded = null;
        }
    }

    private void step(Run run) {
        if (loaded == null || loaded.runId() != run.id()) {
            World world = worlds.get(run.scenario());
            loaded = new Loaded(run.id(), world, new Simulator(world), store.load(run.id()));
        }
        Instant now = clock.instant();
        double seconds = lastTick == null ? 0 : Math.min(MOST_SECONDS_PER_TICK, Duration.between(lastTick, now).toMillis() / 1000.0);
        lastTick = now;
        Instant target = run.simNow().plusMillis(Math.round(seconds * run.speed() * 1000));
        if (target.isAfter(run.simEnd())) {
            target = run.simEnd();
        }

        var out = new Outbox();
        List<Command> applied = new ArrayList<>();
        for (Command command : commands.pending(run.id())) {
            apply(command, run.simNow(), out);
            applied.add(command);
        }
        for (SimShipment s : loaded.shipments().values()) {
            if (!s.state.delivered && !s.tenderedAt.isAfter(target)) {
                loaded.simulator().advance(s, target, out);
            }
        }
        out.send(kafka);
        simulatedMinutes.increment(Duration.between(run.simNow(), target).toSeconds() / 60.0);

        boolean finished = target.equals(run.simEnd())
                || loaded.shipments().values().stream().allMatch(s -> s.state.delivered || s.state.stranded);
        Instant reached = target;
        transaction.executeWithoutResult(status -> {
            store.save(loaded.shipments().values());
            applied.forEach(c -> commands.applied(c.id(), results.getOrDefault(c.id(), "applied")));
            runs.advance(run.id(), reached);
            if (finished) {
                runs.setStatus(run.id(), "FINISHED");
            }
        });
        results.clear();
        if (finished) {
            log.info("Run {} finished at {}", run.id(), reached);
        }
    }

    private final Map<Long, String> results = new java.util.HashMap<>();

    /** Applies a change asked for through the API, if it is still possible. */
    private void apply(Command command, Instant now, Outbox out) {
        SimShipment s = loaded.shipments().get(command.shipmentId());
        if (s == null || s.state.delivered) {
            results.put(command.id(), "not applied: the shipment has been delivered");
            return;
        }
        switch (command.kind()) {
            case "HOLD" -> {
                @SuppressWarnings("unchecked")
                var airports = (Collection<String>) command.body().get("airports");
                s.state.holds.addAll(airports);
                loaded.simulator().forget(s.id);
                s.changed = true;
                results.put(command.id(), "applied");
            }
            case "REBOOK" -> results.put(command.id(), rebook(s, command, now, out));
            default -> results.put(command.id(), "not applied: unknown kind " + command.kind());
        }
    }

    private String rebook(SimShipment s, Command command, Instant now, Outbox out) {
        @SuppressWarnings("unchecked")
        var ids = (List<String>) command.body().get("flights");
        List<Flight> flights = new ArrayList<>();
        for (String id : ids) {
            flights.add(loaded.world().flights().find(id).orElse(null));
        }
        if (flights.contains(null) || flights.isEmpty()) {
            return "not applied: a flight isn't on the board";
        }
        Flight first = flights.getFirst();
        if (first.scheduledDeparture().isBefore(now.plus(REBOOK_NOTICE)) || first.cancellationKnownAt(now)) {
            return "not applied: " + first.label() + " leaves too soon or was cancelled";
        }
        String from = s.state.place == Place.IN_FLIGHT
                ? s.legs.stream().filter(l -> l.status == LegStatus.DEPARTED).map(l -> l.destination).findFirst().orElse(null)
                : s.state.airport;
        if (!first.origin().equals(from)) {
            return "not applied: the shipment won't be at " + first.origin();
        }
        for (Leg leg : s.legs) {
            if (leg.status == LegStatus.PLANNED) {
                leg.status = LegStatus.REPLACED;
                leg.changed = true;
            }
        }
        var itinerary = new Itinerary(flights);
        Simulator.addLegs(s, itinerary, "THERMAROUTE");
        loaded.simulator().forget(s.id);
        s.changed = true;
        out.event(ShipmentEvent.of(s.id, s.runId, EventKind.REBOOKED, now, "command-" + command.id(), Map.of(
                "by", "THERMAROUTE", "airport", from, "flights", Simulator.describe(itinerary),
                "scheduledArrival", itinerary.scheduledArrival().toString())));
        return "applied";
    }

    /** Collects messages during a tick, and sends them all at the end. */
    static final class Outbox implements Output {
        private final List<Reading> readings = new ArrayList<>();
        private final List<ShipmentEvent> events = new ArrayList<>();

        @Override
        public void reading(Reading reading) {
            readings.add(reading);
        }

        @Override
        public void event(ShipmentEvent event) {
            events.add(event);
        }

        void send(KafkaTemplate<String, Object> kafka) {
            List<CompletableFuture<?>> sent = new ArrayList<>();
            for (ShipmentEvent event : events) {
                sent.add(kafka.send(Topics.EVENTS, event.shipmentId(), event));
            }
            for (Reading reading : readings) {
                sent.add(kafka.send(Topics.READINGS, reading.shipmentId(), reading));
            }
            kafka.flush();
            try {
                CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).get(15, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("Kafka didn't take the messages", e);
            }
        }
    }
}
