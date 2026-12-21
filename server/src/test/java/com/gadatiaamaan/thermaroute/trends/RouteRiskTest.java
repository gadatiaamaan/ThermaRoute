package com.gadatiaamaan.thermaroute.trends;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RouteRiskTest {

    private static RouteRisk risk;

    @BeforeAll
    static void load() {
        Airports airports = Airports.load();
        risk = new RouteRisk(airports, DelayModel.load(), new TypicalWeather(airports));
    }

    @Test
    void insulinInABlanketIsRiskierInPhoenixInJulyThanInJanuary() {
        var july = risk.cell("PHX", 7, 15, Products.INSULIN, Containers.BLANKET);
        var january = risk.cell("PHX", 1, 15, Products.INSULIN, Containers.BLANKET);
        assertThat(july.airMean()).isGreaterThan(january.airMean() + 15);
        assertThat(july.minutesOutMedian()).isGreaterThan(january.minutesOutMedian());
        assertThat(july.chanceExcursion()).isGreaterThan(0.5);
    }

    @Test
    void aPassiveBoxHoldsWhereABlanketDoesNot() {
        var blanket = risk.cell("PHX", 7, 15, Products.INSULIN, Containers.BLANKET);
        var box = risk.cell("PHX", 7, 15, Products.INSULIN, Containers.BOX_96);
        assertThat(box.chanceExcursion()).isLessThan(blanket.chanceExcursion());
    }

    @Test
    void aBlanketCannotKeepInsulinInRangeInAnySeason() {
        // Too cold on a January ramp, too warm in a 14 °C hold: a blanket only slows change down.
        assertThat(risk.cell("ORD", 1, 7, Products.INSULIN, Containers.BLANKET).chanceExcursion()).isGreaterThan(0.9);
        assertThat(risk.cell("ORD", 5, 7, Products.INSULIN, Containers.BLANKET).chanceExcursion()).isGreaterThan(0.9);
    }

    @Test
    void aPassiveBoxRidesOutAJanuaryMorningInChicago() {
        assertThat(risk.cell("ORD", 1, 7, Products.INSULIN, Containers.BOX_48).chanceExcursion()).isLessThan(0.1);
    }

    @Test
    void coversEveryAirportAndMonth() {
        var cells = risk.byMonth(Products.TABLETS, Containers.BOX_48, 14);
        assertThat(cells).hasSize(17 * 12);
        assertThat(cells).allSatisfy(c -> {
            assertThat(c.chanceExcursion()).isBetween(0.0, 1.0);
            assertThat(c.chanceLateHour()).isBetween(0.0, 1.0);
        });
    }
}
