package com.gadatiaamaan.thermaroute.weather;

import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The hourly weather reports from a replayed day (data/scenarios/&lt;day&gt;/weather.csv). Temperatures between
 * reports are read along a straight line. Outside the reports it falls back to the usual weather.
 */
public final class RecordedWeather implements WeatherSource {

    private record Report(Instant observed, double temperature, double cloud, boolean thunder) {
    }

    /** A report is used for cloud and storms for this long either side of when it was made. */
    private static final Duration REPORT_COVERS = Duration.ofMinutes(45);

    private final Map<String, List<Report>> byAirport = new HashMap<>();
    private final WeatherSource fallback;

    public RecordedWeather(String scenario, WeatherSource fallback) {
        this.fallback = fallback;
        String path = "/data/scenarios/" + scenario + "/weather.csv";
        try (InputStream in = RecordedWeather.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No recorded weather for " + scenario);
            }
            var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            reader.readLine();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] f = line.split(",", -1);
                byAirport.computeIfAbsent(f[0], key -> new ArrayList<>()).add(new Report(
                        Instant.parse(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                        Boolean.parseBoolean(f[4])));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byAirport.values().forEach(list -> list.sort((a, b) -> a.observed().compareTo(b.observed())));
    }

    @Override
    public Conditions at(String airport, Instant when) {
        List<Report> reports = byAirport.get(airport);
        if (reports == null || reports.isEmpty() || when.isBefore(reports.getFirst().observed())
                || when.isAfter(reports.getLast().observed())) {
            return fallback.at(airport, when);
        }
        int after = firstAtOrAfter(reports, when);
        Report next = reports.get(after);
        Report previous = after == 0 ? next : reports.get(after - 1);
        double span = Duration.between(previous.observed(), next.observed()).toSeconds();
        double share = span == 0 ? 0 : Duration.between(previous.observed(), when).toSeconds() / span;
        Report nearest = share < 0.5 ? previous : next;
        boolean thunder = (previous.thunder() && !when.isAfter(previous.observed().plus(REPORT_COVERS)))
                || (next.thunder() && !when.isBefore(next.observed().minus(REPORT_COVERS)));
        return new Conditions(previous.temperature() + (next.temperature() - previous.temperature()) * share,
                nearest.cloud(), thunder, Source.RECORDED);
    }

    @Override
    public boolean thunderBetween(String airport, Instant from, Instant to) {
        List<Report> reports = byAirport.get(airport);
        if (reports == null) {
            return false;
        }
        for (int i = firstAtOrAfter(reports, from); i < reports.size() && reports.get(i).observed().isBefore(to); i++) {
            if (reports.get(i).thunder()) {
                return true;
            }
        }
        return false;
    }

    private static int firstAtOrAfter(List<Report> reports, Instant when) {
        int lo = 0;
        int hi = reports.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (reports.get(mid).observed().isBefore(when)) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }
}
