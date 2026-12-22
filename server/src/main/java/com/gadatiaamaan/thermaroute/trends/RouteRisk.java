package com.gadatiaamaan.thermaroute.trends;

import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.delays.Distribution;
import com.gadatiaamaan.thermaroute.journey.Handling;
import com.gadatiaamaan.thermaroute.reference.Airport;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.Sun;
import com.gadatiaamaan.thermaroute.thermal.Surroundings;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How risky it is to send a product out of an airport, by month and hour of departure, from 2024's weather and
 * delays. It plays out the departure many times: out to the apron, into the hold, any delay, and the first two
 * hours of flight, with the air temperature drawn from what was usual at that hour and month.
 *
 * This only covers leaving the airport, which is where most time out of range happens. It answers questions
 * like "should insulin in a blanket leave Phoenix at 3 pm in July?"
 */
public class RouteRisk {

    /** One cell: departing from an airport in a month at an hour. */
    public record Cell(String airport, int month, int hour, double chanceExcursion, double minutesOutMedian,
                       double chanceLateHour, double airMean) {
    }

    static final int SAMPLES = 400;
    private static final double STEP_HOURS = 5 / 60.0;
    private static final double ON_APRON_HOURS = Handling.ON_APRON.toMinutes() / 60.0;
    /** Cargo is loaded this long before the scheduled departure. */
    private static final double LOADED_BEFORE_MINUTES =
            Handling.OUT_BEFORE_DEPARTURE.minus(Handling.ON_APRON).toMinutes();

    private final Airports airports;
    private final DelayModel delays;
    private final TypicalWeather typical;
    private final Map<String, Cell> cache = new ConcurrentHashMap<>();

    public RouteRisk(Airports airports, DelayModel delays, TypicalWeather typical) {
        this.airports = airports;
        this.delays = delays;
        this.typical = typical;
    }

    /** Every airport and month, for departures at one local hour. */
    public List<Cell> byMonth(Product product, ContainerType container, int hour) {
        List<Cell> cells = new ArrayList<>();
        for (Airport airport : airports.all()) {
            for (int month = 1; month <= 12; month++) {
                cells.add(cell(airport.code(), month, hour, product, container));
            }
        }
        return cells;
    }

    /** One airport, every month and hour. */
    public List<Cell> byHour(String airport, Product product, ContainerType container) {
        List<Cell> cells = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            for (int hour = 0; hour < 24; hour++) {
                cells.add(cell(airport, month, hour, product, container));
            }
        }
        return cells;
    }

    public Cell cell(String code, int month, int hour, Product product, ContainerType container) {
        String key = code + "|" + month + "|" + hour + "|" + product.code() + "|" + container.code();
        return cache.computeIfAbsent(key, k -> compute(code, month, hour, product, container));
    }

    private Cell compute(String code, int month, int hour, Product product, ContainerType container) {
        Airport airport = airports.get(code);
        Instant departure = ZonedDateTime.of(LocalDate.of(2024, month, 15), LocalTime.of(hour, 0), airport.timeZone())
                .toInstant();
        Distribution delay = delays.planning(code, "*", departure, airport.timeZone());
        var usual = typical.typical(code, departure);
        var random = new SplittableRandom(code.hashCode() * 31L + month * 24L + hour);
        Place inside = airport.coolRoom() ? Place.COOL_ROOM : Place.WAREHOUSE;
        double[] minutesOut = new double[SAMPLES];
        int excursions = 0;
        for (int i = 0; i < SAMPLES; i++) {
            double late = Math.max(0, delay.draw(random));
            double airError = random.nextGaussian() * usual.spread();
            var plan = new ArrayList<double[]>();   // {place ordinal, hours}
            // As in Journey: the part of a delay known in time is spent inside, and the rest in the plane at the gate.
            double catches = Handling.DELAY_THAT_CATCHES_CARGO.toMinutes();
            plan.add(new double[] {inside.ordinal(), 2 + Math.max(0, late - catches) / 60.0});
            plan.add(new double[] {Place.RAMP.ordinal(), ON_APRON_HOURS});
            plan.add(new double[] {Place.AIRCRAFT_GROUND.ordinal(), (LOADED_BEFORE_MINUTES + Math.min(late, catches)) / 60.0});
            plan.add(new double[] {Place.IN_FLIGHT.ordinal(), 2});
            ContainerState state = ThermalModel.packed(container);
            Instant t = departure.minusSeconds(Math.round((2 + ON_APRON_HOURS + LOADED_BEFORE_MINUTES / 60.0) * 3600));
            double out = 0;
            for (double[] stage : plan) {
                Place place = Place.values()[(int) stage[0]];
                for (double done = 0; done < stage[1] - 1e-9; done += STEP_HOURS) {
                    double hours = Math.min(STEP_HOURS, stage[1] - done);
                    double air = typical.typical(code, t).mean() + airError;
                    double elevation = Sun.elevation(airport.latitude(), airport.longitude(), t);
                    double around = Surroundings.temperature(place, product.temperatureClass(), air, usual.cloud(), elevation);
                    state = ThermalModel.step(container, Unit.NOMINAL, state, around, hours, Surroundings.powered(place));
                    if (!product.inRange(state.temperature())) {
                        out += hours * 60;
                    }
                    t = t.plusSeconds(Math.round(hours * 3600));
                }
            }
            minutesOut[i] = out;
            if (out > 0) {
                excursions++;
            }
        }
        Arrays.sort(minutesOut);
        return new Cell(code, month, hour, round(excursions / (double) SAMPLES), round(minutesOut[SAMPLES / 2]),
                round(delay.chanceAtLeast(60)), round(usual.mean()));
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
