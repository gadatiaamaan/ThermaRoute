package com.gadatiaamaan.thermaroute.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings, from application.yml or environment variables.
 *
 * @param apiKey         if set, changes through the API need this in an X-Api-Key header
 * @param tick           how often the simulation steps, in real time
 * @param forecastEvery  how often each shipment gets a new forecast, in simulated time
 * @param samples        versions of the trip each forecast plays out
 * @param shipments      shipments in a new run, unless the request says otherwise
 * @param speed          simulated seconds per real second in a new run, unless the request says otherwise
 */
@ConfigurationProperties("thermaroute")
public record ThermaRouteProperties(String apiKey, Duration tick, Duration forecastEvery, int samples, int shipments,
                                    double speed, Sources sources, Reports reports) {

    /** Where the live data comes from. */
    public record Sources(String aviationWeather, String faa, Duration timeout) {
    }

    /**
     * Writing deviation reports with a language model. Without a key, reports are written from a template.
     *
     * @param geminiKey   a Google AI Studio key, which has a free tier
     * @param geminiModel the model to use
     */
    public record Reports(String geminiKey, String geminiModel, String geminiUrl, Duration timeout) {
    }
}
