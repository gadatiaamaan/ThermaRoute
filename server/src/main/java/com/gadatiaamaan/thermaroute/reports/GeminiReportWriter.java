package com.gadatiaamaan.thermaroute.reports;

import com.fasterxml.jackson.databind.JsonNode;
import com.gadatiaamaan.thermaroute.config.ThermaRouteProperties;
import com.gadatiaamaan.thermaroute.messages.Json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Writes a deviation report with Google's Gemini, which reads better than the template for a long or eventful
 * trip. Only used when a key is set. Its report must pass the fact check, or the template's is used instead.
 */
@Component
public class GeminiReportWriter implements ReportWriter {

    static final String INSTRUCTIONS = """
            You write temperature deviation reports for a pharmaceutical quality team. Write the report for the \
            shipment described by the JSON facts below.

            Rules:
            - State only what the facts say. Do not add causes, numbers, times, flights, airports, people, or \
            advice that are not in them. If something is unknown, say it is unknown.
            - Write times as they appear in the facts, converted to the form "19 Jul 2024 14:05 UTC".
            - Start with a two or three sentence summary: did the product stay in range, and can it be used.
            - Then sections: Flights, Disruptions, Excursions, What was done, Alerts, Record. Leave out a section \
            with nothing in it.
            - In Record, give the number of audit entries, whether the trail checks out, and its latest hash.
            - Use Markdown. Plain, factual English. No more than 450 words.

            Facts:
            """;

    private final ThermaRouteProperties.Reports settings;
    private final HttpClient http;

    public GeminiReportWriter(ThermaRouteProperties props) {
        this.settings = props.reports();
        this.http = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
    }

    public boolean available() {
        return settings.geminiKey() != null && !settings.geminiKey().isBlank();
    }

    @Override
    public String name() {
        return "gemini:" + settings.geminiModel();
    }

    @Override
    public String write(Facts facts) throws Exception {
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("role", "user",
                        "parts", List.of(Map.of("text", INSTRUCTIONS + Json.text(facts))))),
                "generationConfig", Map.of("temperature", 0.1, "maxOutputTokens", 2048));
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.geminiUrl() + "/v1beta/models/"
                        + settings.geminiModel() + ":generateContent"))
                .timeout(settings.timeout())
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", settings.geminiKey())
                .POST(HttpRequest.BodyPublishers.ofByteArray(Json.write(body)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Gemini answered " + response.statusCode());
        }
        JsonNode parts = Json.MAPPER.readTree(response.body()).path("candidates").path(0).path("content").path("parts");
        var text = new StringBuilder();
        parts.forEach(part -> text.append(part.path("text").asText("")));
        if (text.isEmpty()) {
            throw new IllegalStateException("Gemini sent no report");
        }
        return text.toString().strip();
    }
}
