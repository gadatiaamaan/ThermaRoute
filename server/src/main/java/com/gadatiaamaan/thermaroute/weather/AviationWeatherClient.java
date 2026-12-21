package com.gadatiaamaan.thermaroute.weather;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Reads current reports (METAR) and forecasts (TAF) from the National Weather Service's Aviation Weather Center,
 * aviationweather.gov/data/api. It is free and needs no key.
 */
public class AviationWeatherClient {

    /** One airport's latest report. */
    public record Report(String airport, Instant observed, double temperature, double cloud, boolean thunder) {
    }

    /** One period of a forecast. */
    public record ForecastPeriod(Instant from, Instant to, double cloud, boolean thunder, boolean temporary) {
    }

    private final RestClient http;

    public AviationWeatherClient(String baseUrl, Duration timeout) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(timeout);
        requests.setReadTimeout(timeout);
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requests)
                .defaultHeader("User-Agent", "ThermaRoute (open-source cold chain monitor)").build();
    }

    /** Latest reports, keyed by the airport's three-letter code. */
    public Map<String, Report> reports(Collection<String> airports) {
        JsonNode body = http.get().uri("/api/data/metar?ids={ids}&format=json", icao(airports))
                .retrieve().body(JsonNode.class);
        Map<String, Report> result = new HashMap<>();
        if (body == null) {
            return result;
        }
        for (JsonNode node : body) {
            if (!node.hasNonNull("temp")) {
                continue;
            }
            String code = node.get("icaoId").asText().substring(1);
            String raw = node.path("rawOb").asText("");
            result.put(code, new Report(code, Instant.ofEpochSecond(node.get("obsTime").asLong()),
                    node.get("temp").asDouble(), cloud(node.path("clouds")), hasThunder(raw)));
        }
        return result;
    }

    /** Forecast periods, keyed by the airport's three-letter code. */
    public Map<String, List<ForecastPeriod>> forecasts(Collection<String> airports) {
        JsonNode body = http.get().uri("/api/data/taf?ids={ids}&format=json", icao(airports))
                .retrieve().body(JsonNode.class);
        Map<String, List<ForecastPeriod>> result = new HashMap<>();
        if (body == null) {
            return result;
        }
        for (JsonNode node : body) {
            String code = node.get("icaoId").asText().substring(1);
            List<ForecastPeriod> periods = new ArrayList<>();
            for (JsonNode period : node.path("fcsts")) {
                String change = period.path("fcstChange").asText("");
                periods.add(new ForecastPeriod(Instant.ofEpochSecond(period.get("timeFrom").asLong()),
                        Instant.ofEpochSecond(period.get("timeTo").asLong()), cloud(period.path("clouds")),
                        hasThunder(period.path("wxString").asText("")),
                        change.equals("TEMPO") || change.equals("PROB")));
            }
            result.put(code, periods);
        }
        return result;
    }

    private static String icao(Collection<String> airports) {
        return String.join(",", airports.stream().map(code -> "K" + code).toList());
    }

    /** Share of the sky covered, from the thickest layer reported. */
    static double cloud(JsonNode layers) {
        double most = 0;
        for (JsonNode layer : layers) {
            most = Math.max(most, switch (layer.path("cover").asText("")) {
                case "FEW" -> 0.2;
                case "SCT" -> 0.45;
                case "BKN" -> 0.75;
                case "OVC", "OVX" -> 1.0;
                default -> 0.0;
            });
        }
        return most;
    }

    /** Thunderstorms appear in weather codes as TS, for example TSRA or +TSRA or VCTS. */
    static boolean hasThunder(String weather) {
        for (String word : weather.split("\\s+")) {
            if (word.contains("TS") && !word.startsWith("RMK")) {
                return true;
            }
            if (word.equals("RMK")) {
                break;
            }
        }
        return false;
    }
}
