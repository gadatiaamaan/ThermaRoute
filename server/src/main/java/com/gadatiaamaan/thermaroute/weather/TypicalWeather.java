package com.gadatiaamaan.thermaroute.weather;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * The usual weather at each airport, by month and hour of the day, from every hourly report of 2024
 * (data/conditions.json, made by data/build.py).
 */
public final class TypicalWeather implements WeatherSource {

    /**
     * Usual weather for one airport, month, and local hour.
     *
     * @param warm         temperature only 10% of reports were above
     * @param cool         temperature only 10% of reports were below
     * @param thunderShare share of reports with thunderstorms
     */
    public record Typical(double mean, double warm, double cool, double cloud, double thunderShare) {

        /** The spread of temperatures, as a standard deviation, assuming they are roughly normal. */
        public double spread() {
            return Math.max(0.5, (warm - cool) / 2.563);
        }
    }

    private final Airports airports;
    private final Map<String, Typical> byKey = new HashMap<>();

    public TypicalWeather(Airports airports) {
        this.airports = airports;
        try (InputStream in = TypicalWeather.class.getResourceAsStream("/data/conditions.json")) {
            JsonNode root = new ObjectMapper().readTree(in);
            root.fields().forEachRemaining(airport -> airport.getValue().fields().forEachRemaining(month -> {
                for (JsonNode hour : month.getValue()) {
                    byKey.put(key(airport.getKey(), Integer.parseInt(month.getKey()), hour.get(0).asInt()),
                            new Typical(hour.get(1).asDouble(), hour.get(2).asDouble(), hour.get(3).asDouble(),
                                    hour.get(4).asDouble(), hour.get(5).asDouble()));
                }
            }));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Typical typical(String airport, Instant when) {
        ZonedDateTime local = when.atZone(airports.get(airport).timeZone());
        Typical found = byKey.get(key(airport, local.getMonthValue(), local.getHour()));
        if (found == null) {
            throw new IllegalStateException("No typical weather for " + airport + " at " + local);
        }
        return found;
    }

    @Override
    public Conditions at(String airport, Instant when) {
        // Blend the two hours on either side, so the temperature changes smoothly through the day.
        Instant hourStart = when.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
        double share = (when.getEpochSecond() - hourStart.getEpochSecond()) / 3600.0;
        Typical a = typical(airport, hourStart);
        Typical b = typical(airport, hourStart.plusSeconds(3600));
        return new Conditions(a.mean() + (b.mean() - a.mean()) * share, a.cloud() + (b.cloud() - a.cloud()) * share,
                false, Source.TYPICAL);
    }

    @Override
    public boolean thunderBetween(String airport, Instant from, Instant to) {
        return false;
    }

    private static String key(String airport, int month, int hour) {
        return airport + "|" + month + "|" + hour;
    }
}
