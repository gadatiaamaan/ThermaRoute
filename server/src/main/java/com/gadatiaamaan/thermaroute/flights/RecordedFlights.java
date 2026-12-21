package com.gadatiaamaan.thermaroute.flights;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The real flights of a replayed day and the day after, with their real delays and cancellations, from the
 * Bureau of Transportation Statistics (data/scenarios/&lt;day&gt;/flights.csv).
 */
public final class RecordedFlights {

    private RecordedFlights() {
    }

    public static IndexedFlights load(String scenario) {
        String path = "/data/scenarios/" + scenario + "/flights.csv";
        try (InputStream in = RecordedFlights.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No recorded flights for " + scenario);
            }
            var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            reader.readLine();
            List<Flight> flights = new ArrayList<>();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] f = line.split(",", -1);
                flights.add(new Flight(f[0], f[1], f[2], f[3], Instant.parse(f[4]), Instant.parse(f[5]),
                        time(f[6]), time(f[7]), Boolean.parseBoolean(f[8]), Boolean.parseBoolean(f[9])));
            }
            return new IndexedFlights(flights);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Instant time(String value) {
        return value.isEmpty() ? null : Instant.parse(value);
    }
}
