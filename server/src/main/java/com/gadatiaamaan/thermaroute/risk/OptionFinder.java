package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.journey.Handling;
import com.gadatiaamaan.thermaroute.risk.Option.Kind;
import com.gadatiaamaan.thermaroute.risk.Picture.KnownLeg;
import com.gadatiaamaan.thermaroute.routing.Itinerary;
import com.gadatiaamaan.thermaroute.routing.RouteFinder;
import com.gadatiaamaan.thermaroute.simulation.LegStatus;
import com.gadatiaamaan.thermaroute.simulation.Simulator;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Works out what can be done about a shipment, and forecasts each choice the same way so they can be compared.
 *
 * <ul>
 *   <li>Keep the plan.</li>
 *   <li>Hold it in cool rooms: at each airport still ahead that has one, it waits inside until just before its
 *       flight actually leaves, instead of going out to the apron on schedule.</li>
 *   <li>Rebook it from the next airport it will be on the ground at, onto the flights that arrive soonest.</li>
 * </ul>
 *
 * A choice is recommended only if it lowers the chance of ruin by at least 10 points and by at least a quarter,
 * so ThermaRoute doesn't move shipments around for small or uncertain gains.
 */
public final class OptionFinder {

    static final double SMALLEST_GAIN = 0.10;
    static final double SMALLEST_SHARE = 0.25;
    private static final int REBOOKINGS = 3;
    /** Cargo already in the plane can still be taken off if it leaves at least this much later. */
    private static final Duration OFFLOAD_NOTICE = Duration.ofMinutes(45);

    private final World world;
    private final Forecaster forecaster;

    public OptionFinder(World world, Forecaster forecaster) {
        this.world = world;
        this.forecaster = forecaster;
    }

    public List<Option> options(Picture picture, Instant now, long seed) {
        if (picture.delivered() || picture.ruined()) {
            return List.of();
        }
        List<Option> options = new ArrayList<>();
        Forecast keep = forecaster.forecast(picture, now, seed);
        options.add(new Option("keep", Kind.KEEP, "Keep the plan", "Stay on the booked flights.",
                List.of(), List.copyOf(picture.holds()), keep, false));

        Set<String> holds = new LinkedHashSet<>(picture.holds());
        for (KnownLeg leg : picture.activeLegs()) {
            if (leg.status() == LegStatus.PLANNED && world.coolRoom(leg.origin())) {
                holds.add(leg.origin());
            }
        }
        if (!holds.equals(picture.holds())) {
            Picture held = picture.withHolds(holds);
            options.add(new Option("hold", Kind.HOLD, "Hold in cool rooms",
                    "Keep the flights, but wait inside at " + String.join(", ", holds)
                            + " until 35 minutes before each flight leaves, instead of going out to the apron on schedule.",
                    List.of(), List.copyOf(holds), forecaster.forecast(held, now, seed), false));
        }

        for (Itinerary itinerary : rebookings(picture, now)) {
            Picture moved = picture.withLegs(replaceFrom(picture, itinerary));
            options.add(new Option("rebook:" + itinerary.first().id(), Kind.REBOOK, "Rebook on " + itinerary.describe(),
                    "Take it off its next flight and put it on " + itinerary.describe() + ", due to arrive "
                            + itinerary.scheduledArrival() + ".",
                    Simulator.describe(itinerary), List.copyOf(picture.holds()), forecaster.forecast(moved, now, seed), false));
        }

        Option best = options.stream().min(Comparator.comparingDouble((Option o) -> o.forecast().chanceRuined())
                .thenComparing(o -> o.forecast().arrivalMedian())).orElseThrow();
        double gain = keep.chanceRuined() - best.forecast().chanceRuined();
        boolean worthIt = best.kind() != Kind.KEEP && gain >= SMALLEST_GAIN && gain >= SMALLEST_SHARE * keep.chanceRuined();
        Option chosen = worthIt ? best : options.getFirst();
        List<Option> result = new ArrayList<>();
        for (Option option : options) {
            result.add(option == chosen ? option.asRecommended() : option);
        }
        return result;
    }

    /** Where rebooking can start: the next airport the shipment is on the ground at, and how soon. */
    private List<Itinerary> rebookings(Picture picture, Instant now) {
        List<KnownLeg> active = picture.activeLegs();
        KnownLeg next = active.stream().filter(l -> l.status() == LegStatus.PLANNED).findFirst().orElse(null);
        if (next == null) {
            return List.of();
        }
        String from;
        Instant earliest;
        KnownLeg flying = active.stream().filter(l -> l.status() == LegStatus.DEPARTED).findFirst().orElse(null);
        if (flying != null) {
            from = flying.destination();
            Duration late = Duration.between(flying.scheduledDeparture(), flying.departedAt());
            earliest = flying.scheduledArrival().plus(late).plus(Handling.PLANNED_CONNECTION);
        } else {
            from = next.origin();
            boolean loaded = picture.place() == Place.AIRCRAFT_GROUND;
            if (loaded && Duration.between(now, next.scheduledDeparture()).compareTo(OFFLOAD_NOTICE) < 0) {
                return List.of();
            }
            earliest = now.plus(Handling.SHORTEST_CONNECTION);
        }
        String avoid = next.flightId();
        return new RouteFinder(world.flights()).find(from, picture.destination(), earliest, now, REBOOKINGS + 1,
                        f -> !f.id().equals(avoid)).stream()
                .limit(REBOOKINGS).toList();
    }

    /** The legs flown or being flown, followed by the new flights. */
    static List<KnownLeg> replaceFrom(Picture picture, Itinerary itinerary) {
        List<KnownLeg> legs = new ArrayList<>();
        for (KnownLeg leg : picture.activeLegs()) {
            if (leg.status() != LegStatus.PLANNED) {
                legs.add(leg);
            }
        }
        itinerary.flights().forEach(f -> legs.add(new KnownLeg(f.id(), f.origin(), f.destination(),
                f.scheduledDeparture(), f.scheduledArrival(), LegStatus.PLANNED, null, null)));
        return legs;
    }
}
