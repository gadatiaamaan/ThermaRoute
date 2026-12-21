package com.gadatiaamaan.thermaroute.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.delays.LiveAirportState;
import com.gadatiaamaan.thermaroute.delays.RecordedAirportState;
import com.gadatiaamaan.thermaroute.flights.IndexedFlights;
import com.gadatiaamaan.thermaroute.flights.RecordedFlights;
import com.gadatiaamaan.thermaroute.flights.WeeklySchedule;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.LiveWeather;
import com.gadatiaamaan.thermaroute.weather.RecordedWeather;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

/** Builds the world for each scenario once, and keeps it. */
public class Worlds {

    public static final String LIVE = "live";

    /** Replayed days start at 04:00 UTC, which is just before midnight in the eastern US and evening in the west. */
    private static final int DAY_STARTS_UTC = 4;

    private final Airports airports;
    private final DelayModel delays;
    private final TypicalWeather typical;
    private final LiveWeather liveWeather;
    private final LiveAirportState liveState;
    private final Clock clock;
    private final List<Scenario> scenarios;
    private final Map<String, World> built = new ConcurrentHashMap<>();

    public Worlds(Airports airports, DelayModel delays, TypicalWeather typical, LiveWeather liveWeather,
                  LiveAirportState liveState, Clock clock) {
        this.airports = airports;
        this.delays = delays;
        this.typical = typical;
        this.liveWeather = liveWeather;
        this.liveState = liveState;
        this.clock = clock;
        this.scenarios = loadScenarios();
    }

    public List<Scenario> scenarios() {
        return scenarios;
    }

    public Scenario scenario(String id) {
        return scenarios.stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("There is no scenario " + id));
    }

    public World get(String scenario) {
        return built.computeIfAbsent(scenario, this::build);
    }

    /** Today's world is rebuilt each time a run starts, so its flights get today's conditions. */
    public World freshLive() {
        built.remove(LIVE);
        return get(LIVE);
    }

    private World build(String scenario) {
        if (scenario.equals(LIVE)) {
            Instant now = clock.instant();
            LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
            var scheduled = WeeklySchedule.load().between(today.minusDays(1), today.plusDays(2),
                    code -> airports.get(code).timeZone());
            var flights = new IndexedFlights(SampledOutcomes.apply(scheduled, delays, liveState, airports, now,
                    today.toEpochDay()));
            return new World(LIVE, now, flights, liveWeather, liveState, airports, delays, typical);
        }
        scenario(scenario);
        IndexedFlights flights = RecordedFlights.load(scenario);
        Instant day = LocalDate.parse(scenario).atTime(DAY_STARTS_UTC, 0).toInstant(ZoneOffset.UTC);
        return new World(scenario, day, flights, new RecordedWeather(scenario, typical),
                new RecordedAirportState(flights, delays), airports, delays, typical);
    }

    private static List<Scenario> loadScenarios() {
        try (InputStream in = Worlds.class.getResourceAsStream("/data/scenarios/index.json")) {
            List<Scenario> list = new ArrayList<>();
            for (JsonNode node : new ObjectMapper().readTree(in)) {
                list.add(new Scenario(node.get("id").asText(), node.get("name").asText(),
                        node.get("summary").asText(), node.get("flightsThatDay").asInt(),
                        node.get("cancelledShare").asDouble(), node.get("hourLateShare").asDouble()));
            }
            return List.copyOf(list);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ZoneId zone(String airport) {
        return airports.get(airport).timeZone();
    }
}
