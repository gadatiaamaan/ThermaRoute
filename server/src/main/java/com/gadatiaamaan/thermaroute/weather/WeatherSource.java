package com.gadatiaamaan.thermaroute.weather;

import java.time.Instant;

/** Where the simulation and the forecasts get their weather. */
public interface WeatherSource {

    /** The weather at an airport at a moment, past or future. */
    Conditions at(String airport, Instant when);

    /** Whether a thunderstorm was reported at the airport between two moments. */
    boolean thunderBetween(String airport, Instant from, Instant to);
}
