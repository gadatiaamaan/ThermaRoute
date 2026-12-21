package com.gadatiaamaan.thermaroute.flights;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A normal week of flights between the airports (the week of 7 October 2024, from data/schedule-week.csv), laid
 * over any dates. Used when ThermaRoute runs on today's date, where there is no record of what happened.
 */
public final class WeeklySchedule {

    /** One scheduled flight in the reference week. */
    public record Entry(int weekday, String carrier, String number, String origin, String destination,
                        LocalTime localDeparture, int scheduledMinutes) {
    }

    private final List<Entry> entries;

    public WeeklySchedule(List<Entry> entries) {
        this.entries = List.copyOf(entries);
    }

    public static WeeklySchedule load() {
        try (InputStream in = WeeklySchedule.class.getResourceAsStream("/data/schedule-week.csv")) {
            var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            reader.readLine();
            List<Entry> entries = new ArrayList<>();
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                String[] f = line.split(",", -1);
                entries.add(new Entry(Integer.parseInt(f[0]), f[1], f[2], f[3], f[4], LocalTime.parse(f[5]),
                        Integer.parseInt(f[6])));
            }
            return new WeeklySchedule(entries);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The scheduled flights on each date from first to last, in each airport's own time, with no outcomes yet.
     *
     * @param zoneOf the time zone of each airport
     */
    public List<Flight> between(LocalDate first, LocalDate last, Function<String, ZoneId> zoneOf) {
        List<Flight> flights = new ArrayList<>();
        for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
            int weekday = date.getDayOfWeek().getValue();
            for (Entry entry : entries) {
                if (entry.weekday() == weekday) {
                    var departure = date.atTime(entry.localDeparture()).atZone(zoneOf.apply(entry.origin())).toInstant();
                    flights.add(new Flight(entry.carrier(), entry.number(), entry.origin(), entry.destination(),
                            departure, departure.plus(Duration.ofMinutes(entry.scheduledMinutes())), null, null,
                            false, false));
                }
            }
        }
        return flights;
    }
}
