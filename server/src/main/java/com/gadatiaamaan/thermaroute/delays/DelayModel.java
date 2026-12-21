package com.gadatiaamaan.thermaroute.delays;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * How late flights leave, learned from every 2024 flight between the airports (data/delay-model.json, made by
 * data/build.py, which also tests it on days it wasn't built from: see docs/MODELS.md).
 *
 * The planning model knows only the schedule: the airport, airline, month, and time of day. The same-day model
 * also knows how the airport is running (how many recent departures were cancelled or late) and whether there are
 * thunderstorms. Both look for the narrowest group of flights that had enough flights to measure, and use a
 * broader group otherwise.
 */
public final class DelayModel {

    /** Facts about a route that don't depend on the day. */
    public record Route(double flightsPerDay, int scheduledMinutes, double gainedInAir, double gainedInAirSpread,
                        int miles) {
    }

    private final double[] levels;
    private final int[][] hourGroups;
    private final double[] runningLimits;
    private final int minimumEarlier;
    private final int flights;
    private final Map<String, Distribution> planning = new HashMap<>();
    private final Map<String, Distribution> sameDay = new HashMap<>();
    private final Map<String, Route> routes = new HashMap<>();

    private DelayModel(JsonNode root) {
        this.levels = doubles(root.get("levels"));
        this.flights = root.get("flights").asInt();
        this.minimumEarlier = root.get("minimumEarlierDepartures").asInt();
        this.runningLimits = doubles(root.get("runningLimits"));
        JsonNode groups = root.get("hourGroups");
        this.hourGroups = new int[groups.size()][];
        for (int i = 0; i < groups.size(); i++) {
            hourGroups[i] = new int[] {groups.get(i).get(0).asInt(), groups.get(i).get(1).asInt()};
        }
        root.get("cells").fields().forEachRemaining(e -> planning.put(e.getKey(), distribution(e.getValue())));
        root.get("sameDay").fields().forEachRemaining(e -> sameDay.put(e.getKey(), distribution(e.getValue())));
        root.get("routes").fields().forEachRemaining(e -> {
            JsonNode r = e.getValue();
            routes.put(e.getKey(), new Route(r.get("flightsPerDay").asDouble(), r.get("scheduledMinutes").asInt(),
                    r.get("gainedInAir").asDouble(), r.get("gainedInAirSpread").asDouble(), r.get("miles").asInt()));
        });
    }

    public static DelayModel load() {
        try (InputStream in = DelayModel.class.getResourceAsStream("/data/delay-model.json")) {
            return new DelayModel(new ObjectMapper().readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What the schedule alone says about a departure. */
    public Distribution planning(String origin, String carrier, Instant scheduledDeparture, ZoneId zone) {
        ZonedDateTime local = scheduledDeparture.atZone(zone);
        int month = local.getMonthValue();
        int group = hourGroup(local.getHour());
        for (String key : new String[] {
                origin + "|" + carrier + "|" + month + "|" + group, origin + "|*|" + month + "|" + group,
                origin + "|" + carrier + "|" + month + "|*", origin + "|*|" + month + "|*", origin + "|*|*|*"}) {
            Distribution found = planning.get(key);
            if (found != null) {
                return found;
            }
        }
        return planning.get("*|*|*|*");
    }

    /**
     * What is known on the day: how the airport is running and whether there are storms. Falls back to the
     * planning model when how the airport is running is unknown.
     *
     * @param running a level from {@link #runningLevel}, or -1 if unknown
     */
    public Distribution sameDay(String origin, String carrier, Instant scheduledDeparture, ZoneId zone, int running,
                                boolean storm) {
        Distribution base = planning(origin, carrier, scheduledDeparture, zone);
        if (running < 0) {
            return base;
        }
        int group = hourGroup(scheduledDeparture.atZone(zone).getHour());
        int s = storm ? 1 : 0;
        for (String key : new String[] {
                origin + "|" + running + "|" + s + "|" + group, origin + "|" + running + "|" + s + "|*",
                "*|" + running + "|" + s + "|" + group, "*|" + running + "|" + s + "|*"}) {
            Distribution found = sameDay.get(key);
            if (found != null) {
                return found;
            }
        }
        return base;
    }

    /**
     * How an airport is running, from recent departures: 0 when under 10% were cancelled or 30+ minutes late, up
     * to 3 when half or more were. -1 when too few flights left to tell.
     */
    public int runningLevel(int earlierDepartures, int cancelledOrLate) {
        if (earlierDepartures < minimumEarlier) {
            return -1;
        }
        double share = (double) cancelledOrLate / earlierDepartures;
        for (int level = 0; level < runningLimits.length; level++) {
            if (share < runningLimits[level]) {
                return level;
            }
        }
        return runningLimits.length;
    }

    public Optional<Route> route(String origin, String destination) {
        return Optional.ofNullable(routes.get(origin + "-" + destination));
    }

    public int flightsMeasured() {
        return flights;
    }

    private int hourGroup(int hour) {
        for (int i = 0; i < hourGroups.length; i++) {
            if (hour >= hourGroups[i][0] && hour < hourGroups[i][1]) {
                return i;
            }
        }
        return hourGroups.length - 1;
    }

    private Distribution distribution(JsonNode cell) {
        return new Distribution(cell.get("n").asInt(), cell.get("cancel").asDouble(), levels, doubles(cell.get("q")));
    }

    private static double[] doubles(JsonNode array) {
        double[] values = new double[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).asDouble();
        }
        return values;
    }
}
