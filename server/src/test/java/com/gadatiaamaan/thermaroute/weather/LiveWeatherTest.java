package com.gadatiaamaan.thermaroute.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Serves the reports and forecasts saved from aviationweather.gov on 21 December 2026. */
class LiveWeatherTest {

    private static final Instant NOW = Instant.parse("2026-12-21T06:10:00Z");

    private HttpServer server;
    private Airports airports;
    private TypicalWeather typical;

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/data/metar", exchange -> send(exchange, "/fixtures/metar.json"));
        server.createContext("/api/data/taf", exchange -> send(exchange, "/fixtures/taf.json"));
        server.start();
        airports = Airports.load();
        typical = new TypicalWeather(airports);
    }

    private void send(com.sun.net.httpserver.HttpExchange exchange, String fixture) throws IOException {
        byte[] body = getClass().getResourceAsStream(fixture).readAllBytes();
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private LiveWeather weather() {
        var client = new AviationWeatherClient("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2));
        return new LiveWeather(client, typical, airports, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void usesTheLatestReportNow() {
        Conditions dfw = weather().at("DFW", NOW);
        assertThat(dfw.source()).isEqualTo(Source.OBSERVED);
        assertThat(dfw.temperature()).isEqualTo(13.9);
        // Broken cloud at 700 feet, overcast at 2,000.
        assertThat(dfw.cloud()).isEqualTo(1.0);
    }

    @Test
    void carriesTheReportForwardWithTheUsualChangeOverTheDay() {
        Instant later = NOW.plus(Duration.ofHours(12));
        Conditions dfw = weather().at("DFW", later);
        double usualChange = typical.at("DFW", later).temperature() - typical.at("DFW", Instant.parse("2026-12-21T05:53:00Z")).temperature();
        assertThat(dfw.source()).isEqualTo(Source.FORECAST);
        assertThat(dfw.temperature()).isCloseTo(13.9 + usualChange, within(0.05));
    }

    @Test
    void airportsWithoutAReportUseTheUsualWeather() {
        assertThat(weather().at("IND", NOW).source()).isEqualTo(Source.TYPICAL);
    }

    @Test
    void whenTheServiceIsDownItUsesTheUsualWeather() {
        server.stop(0);
        var client = new AviationWeatherClient("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(300));
        var weather = new LiveWeather(client, typical, airports, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(weather.at("DFW", NOW).source()).isEqualTo(Source.TYPICAL);
    }
}
