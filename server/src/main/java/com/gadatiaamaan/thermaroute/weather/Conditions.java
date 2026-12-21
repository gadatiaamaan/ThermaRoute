package com.gadatiaamaan.thermaroute.weather;

/**
 * The weather at an airport at one moment.
 *
 * @param temperature outdoor air temperature, °C
 * @param cloud       share of the sky covered, 0 to 1
 * @param thunder     whether thunderstorms were reported or forecast
 * @param source      where the numbers came from
 */
public record Conditions(double temperature, double cloud, boolean thunder, Source source) {

    public enum Source {
        /** A weather report from the day being replayed. */
        RECORDED,
        /** Today's report from the airport. */
        OBSERVED,
        /** Today's report, carried forward with the forecast and the usual change over the day. */
        FORECAST,
        /** What is usual at that airport for the month and hour, from a year of reports. */
        TYPICAL
    }
}
