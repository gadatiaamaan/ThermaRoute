package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.journey.Handling;
import com.gadatiaamaan.thermaroute.reference.Airport;
import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.routing.Itinerary;
import com.gadatiaamaan.thermaroute.routing.RouteFinder;
import com.gadatiaamaan.thermaroute.thermal.Conditioning;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Makes a day's shipments. The lanes lean toward where medicine is made in the US: Indianapolis, the Research
 * Triangle around Raleigh-Durham, New Jersey and Philadelphia, Boston, and the San Francisco Bay Area. Shippers and
 * receivers are made up.
 *
 * Each shipment is booked like a real one: handed over at least three hours before its first flight and put on
 * the flights that arrive soonest by their schedule, nonstop or with one connection.
 */
public final class ShipmentGenerator {

    private static final Map<String, Double> ORIGINS = Map.ofEntries(
            Map.entry("IND", 0.14), Map.entry("RDU", 0.10), Map.entry("PHL", 0.09), Map.entry("EWR", 0.09),
            Map.entry("BOS", 0.09), Map.entry("SFO", 0.08), Map.entry("ORD", 0.07), Map.entry("DFW", 0.07),
            Map.entry("LAX", 0.06), Map.entry("MIA", 0.06), Map.entry("ATL", 0.04), Map.entry("IAH", 0.03),
            Map.entry("JFK", 0.03), Map.entry("CLT", 0.02), Map.entry("DEN", 0.01), Map.entry("PHX", 0.01),
            Map.entry("SEA", 0.01));

    private static final String[] SHIPPERS = {
        "Northfield Biologics", "Carver Pharmaceuticals", "Lakeshore Therapeutics", "Bluestem Labs",
        "Harbor Point Pharma", "Redwood Clinical Supply", "Meridian Biotherapeutics", "Prairie Health Products"};

    /** How likely each product is, and the value range of one shipment of it in US dollars. */
    private record Mix(Product product, double share, long lowValue, long highValue) {
    }

    /** A trip planned to take this long or less, door to door, is short enough for a 24-hour box. */
    static final double SHORT_TRIP_HOURS = 14;

    private static final List<Mix> MIX = List.of(
            new Mix(Products.TABLETS, 0.28, 100_000, 900_000),
            new Mix(Products.INSULIN, 0.22, 40_000, 150_000),
            new Mix(Products.ANTIBODY, 0.20, 200_000, 1_500_000),
            new Mix(Products.VACCINE, 0.18, 50_000, 300_000),
            new Mix(Products.FROZEN_VACCINE, 0.12, 80_000, 400_000));

    /** Shipments are handed over between these local times at their origin. */
    private static final LocalTime FIRST_HANDOVER = LocalTime.of(5, 0);
    private static final Duration HANDOVER_SPREAD = Duration.ofHours(14);

    /** Promised delivery is the scheduled arrival plus this much margin, on top of unloading and handover. */
    private static final Duration DELIVERY_MARGIN = Duration.ofHours(4);

    /** Share of trackers that stop sending in flight and send everything once they land. */
    private static final double QUIET_IN_FLIGHT = 0.3;

    private ShipmentGenerator() {
    }

    public static List<SimShipment> generate(World world, long runId, int count, long seed) {
        var random = new SplittableRandom(seed);
        var finder = new RouteFinder(world.flights());
        LocalDate date = world.day().atZone(ZoneOffset.UTC).toLocalDate();
        List<SimShipment> shipments = new ArrayList<>();
        int number = 0;
        int attempts = 0;
        while (shipments.size() < count && attempts++ < count * 20) {
            String origin = pick(random);
            List<Airport> others = world.airports().all().stream().filter(a -> !a.code().equals(origin)).toList();
            String destination = others.get(random.nextInt(others.size())).code();
            Instant tendered = date.atTime(FIRST_HANDOVER).atZone(world.airports().get(origin).timeZone()).toInstant()
                    .plusSeconds(random.nextLong(HANDOVER_SPREAD.toSeconds()));
            if (tendered.isBefore(world.day())) {
                // Running on today's date: shipments are handed over from now on.
                tendered = world.day().plusSeconds(random.nextLong(HANDOVER_SPREAD.toSeconds()));
            }
            tendered = Instant.ofEpochSecond(tendered.getEpochSecond() / 60 * 60);
            List<Itinerary> options = finder.find(origin, destination, tendered.plus(Handling.ACCEPTANCE_CUTOFF),
                    tendered, 1, f -> true);
            if (options.isEmpty()) {
                continue;
            }
            Itinerary itinerary = options.getFirst();
            number++;
            shipments.add(make(world, runId, number, origin, destination, tendered, itinerary, random));
        }
        return shipments;
    }

    private static SimShipment make(World world, long runId, int number, String origin, String destination,
                                    Instant tendered, Itinerary itinerary, SplittableRandom random) {
        Mix mix = pickMix(random);
        SimShipment s = new SimShipment();
        s.id = "R" + runId + "-" + String.format("%03d", number);
        s.runId = runId;
        s.number = number;
        s.product = mix.product();
        s.shipper = SHIPPERS[random.nextInt(SHIPPERS.length)];
        s.consignee = "Distribution center, " + world.airports().get(destination).city();
        s.origin = origin;
        s.destination = destination;
        s.valueUsd = Math.round((mix.lowValue() + random.nextDouble() * (mix.highValue() - mix.lowValue())) / 1000) * 1000;
        s.tracker = random.nextDouble() < QUIET_IN_FLIGHT ? "BUFFERS_IN_FLIGHT" : "LIVE";
        s.tenderedAt = tendered;
        s.dueAt = itinerary.scheduledArrival().plus(Handling.UNLOADING).plus(Handling.HANDOVER).plus(DELIVERY_MARGIN);
        s.container = containerFor(mix.product(), java.time.Duration.between(tendered, s.dueAt).toMinutes() / 60.0, random);
        int position = 1;
        for (Flight flight : itinerary.flights()) {
            s.legs.add(Leg.of(position++, flight, "PLAN"));
        }
        TrueState state = new TrueState();
        state.unit = Unit.drawn(random);
        state.container = ThermalModel.packed(s.container);
        if (s.container.kind() == com.gadatiaamaan.thermaroute.reference.ContainerType.Kind.PASSIVE) {
            var packed = state.container;
            state.container = new com.gadatiaamaan.thermaroute.thermal.ContainerState(packed.temperature(),
                    Conditioning.drawn(random), packed.battery());
        }
        state.steppedTo = tendered;
        state.nextReading = tendered;
        state.place = world.coolRoom(origin) ? com.gadatiaamaan.thermaroute.thermal.Place.COOL_ROOM
                : com.gadatiaamaan.thermaroute.thermal.Place.WAREHOUSE;
        state.airport = origin;
        Airport at = world.airports().get(origin);
        state.latitude = at.latitude();
        state.longitude = at.longitude();
        s.state = state;
        return s;
    }

    /**
     * Shippers pack for the trip they expect. For a short planned trip, many use a 24-hour box, which is cheaper and
     * lighter, and has little to spare if the trip runs long.
     */
    private static ContainerType containerFor(Product product, double plannedHours, SplittableRandom random) {
        double roll = random.nextDouble();
        boolean shortTrip = plannedHours <= SHORT_TRIP_HOURS;
        return switch (product.code()) {
            case "TABLETS" -> Containers.BLANKET;
            case "INSULIN" -> shortTrip && roll < 0.5 ? Containers.BOX_24 : roll < 0.8 ? Containers.BOX_48 : Containers.BOX_96;
            case "ANTIBODY" -> roll < 0.4 ? Containers.ACTIVE : shortTrip && roll < 0.7 ? Containers.BOX_24 : Containers.BOX_96;
            case "VACCINE" -> shortTrip && roll < 0.5 ? Containers.BOX_24 : roll < 0.8 ? Containers.BOX_48 : Containers.BOX_96;
            case "FROZEN_VACCINE" -> Containers.FROZEN_BOX;
            default -> throw new IllegalArgumentException(product.code());
        };
    }

    private static String pick(SplittableRandom random) {
        double roll = random.nextDouble() * ORIGINS.values().stream().mapToDouble(Double::doubleValue).sum();
        for (var entry : ORIGINS.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            roll -= entry.getValue();
            if (roll <= 0) {
                return entry.getKey();
            }
        }
        return "IND";
    }

    private static Mix pickMix(SplittableRandom random) {
        double roll = random.nextDouble();
        for (Mix mix : MIX) {
            roll -= mix.share();
            if (roll <= 0) {
                return mix;
            }
        }
        return MIX.getLast();
    }
}
