package com.gadatiaamaan.thermaroute.weather;

import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.AviationWeatherClient.ForecastPeriod;
import com.gadatiaamaan.thermaroute.weather.AviationWeatherClient.Report;
import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Today's weather at each airport.
 *
 * US forecasts (TAFs) give cloud and storms but almost never temperature. So the temperature later in the day is
 * the latest report plus the usual change between now and then at that airport: if it is 3 °C warmer than usual
 * now, it is taken to stay 3 °C warmer than usual. If the weather service can't be reached, the usual weather is
 * used, and each value says which it is.
 */
public class LiveWeather implements WeatherSource {

    private static final Logger log = LoggerFactory.getLogger(LiveWeather.class);

    /** Reports come once an hour, so there is no need to ask more often than this. */
    private static final Duration REFRESH = Duration.ofMinutes(10);

    private final AviationWeatherClient client;
    private final TypicalWeather typical;
    private final Airports airports;
    private final Clock clock;

    private volatile Map<String, Report> reports = Map.of();
    private volatile Map<String, List<ForecastPeriod>> forecasts = Map.of();
    private volatile Instant refreshed = Instant.EPOCH;

    public LiveWeather(AviationWeatherClient client, TypicalWeather typical, Airports airports, Clock clock) {
        this.client = client;
        this.typical = typical;
        this.airports = airports;
        this.clock = clock;
    }

    @Override
    public Conditions at(String airport, Instant when) {
        refreshIfOld();
        Report report = reports.get(airport);
        if (report == null) {
            return typical.at(airport, when);
        }
        Duration ahead = Duration.between(report.observed(), when);
        if (ahead.abs().compareTo(Duration.ofMinutes(90)) <= 0) {
            return new Conditions(report.temperature(), report.cloud(), report.thunder(), Source.OBSERVED);
        }
        double usualChange = typical.at(airport, when).temperature() - typical.at(airport, report.observed()).temperature();
        ForecastPeriod period = forecastFor(airport, when);
        double cloud = period != null ? period.cloud() : typical.typical(airport, when).cloud();
        boolean thunder = period != null && period.thunder();
        return new Conditions(report.temperature() + usualChange, cloud, thunder, Source.FORECAST);
    }

    @Override
    public boolean thunderBetween(String airport, Instant from, Instant to) {
        refreshIfOld();
        Report report = reports.get(airport);
        return report != null && report.thunder() && !report.observed().isBefore(from) && report.observed().isBefore(to);
    }

    /** The main forecast period covering the moment, with any temporary changes during it taken into account. */
    private ForecastPeriod forecastFor(String airport, Instant when) {
        ForecastPeriod main = null;
        boolean temporaryThunder = false;
        for (ForecastPeriod period : forecasts.getOrDefault(airport, List.of())) {
            if (!when.isBefore(period.from()) && when.isBefore(period.to())) {
                if (period.temporary()) {
                    temporaryThunder |= period.thunder();
                } else {
                    main = period;
                }
            }
        }
        if (main != null && temporaryThunder) {
            return new ForecastPeriod(main.from(), main.to(), main.cloud(), true, false);
        }
        return main;
    }

    private void refreshIfOld() {
        Instant now = clock.instant();
        if (Duration.between(refreshed, now).compareTo(REFRESH) < 0) {
            return;
        }
        synchronized (this) {
            if (Duration.between(refreshed, now).compareTo(REFRESH) < 0) {
                return;
            }
            refreshed = now;
            var codes = airports.all().stream().map(a -> a.code()).toList();
            try {
                reports = client.reports(codes);
                forecasts = client.forecasts(codes);
            } catch (RuntimeException e) {
                log.warn("Couldn't reach aviationweather.gov, so using the usual weather for now: {}", e.toString());
            }
        }
    }
}
