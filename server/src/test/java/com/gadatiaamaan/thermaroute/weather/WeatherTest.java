package com.gadatiaamaan.thermaroute.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import java.time.Instant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WeatherTest {

    private static TypicalWeather typical;
    private static RecordedWeather july19;

    @BeforeAll
    static void load() {
        typical = new TypicalWeather(Airports.load());
        july19 = new RecordedWeather("2024-07-19", typical);
    }

    @Test
    void phoenixInJulyIsHotterThanSeattle() {
        Instant afternoon = Instant.parse("2024-07-15T23:00:00Z");
        assertThat(typical.at("PHX", afternoon).temperature()).isGreaterThan(38);
        assertThat(typical.at("SEA", afternoon).temperature()).isLessThan(30);
        assertThat(typical.typical("PHX", afternoon).spread()).isPositive();
    }

    @Test
    void recordedTemperaturesAreReadBetweenReports() {
        // The DFW reports on 19 July 2024 at 20:53 and 21:53 UTC.
        double before = july19.at("DFW", Instant.parse("2024-07-19T20:53:00Z")).temperature();
        double after = july19.at("DFW", Instant.parse("2024-07-19T21:53:00Z")).temperature();
        double middle = july19.at("DFW", Instant.parse("2024-07-19T21:23:00Z")).temperature();
        assertThat(middle).isCloseTo((before + after) / 2, within(0.01));
        assertThat(july19.at("DFW", Instant.parse("2024-07-19T21:23:00Z")).source()).isEqualTo(Source.RECORDED);
    }

    @Test
    void theAfternoonInPhoenixOnTheReplayedDayWasOver40() {
        assertThat(july19.at("PHX", Instant.parse("2024-07-19T23:53:00Z")).temperature()).isGreaterThan(40);
    }

    @Test
    void outsideTheRecordingItFallsBackToTheUsualWeather() {
        assertThat(july19.at("DFW", Instant.parse("2024-08-30T12:00:00Z")).source()).isEqualTo(Source.TYPICAL);
    }

    @Test
    void readsCloudAndStormsFromReports() {
        var layers = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        layers.addObject().put("cover", "FEW");
        layers.addObject().put("cover", "BKN");
        assertThat(AviationWeatherClient.cloud(layers)).isEqualTo(0.75);
        assertThat(AviationWeatherClient.hasThunder("METAR KDFW 192153Z 18012KT 10SM TSRA BKN030CB 33/22")).isTrue();
        assertThat(AviationWeatherClient.hasThunder("METAR KDFW 192153Z 18012KT 10SM BKN030 33/22 RMK TSB12E30")).isFalse();
        assertThat(AviationWeatherClient.hasThunder("")).isFalse();
    }
}
