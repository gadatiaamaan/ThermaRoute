package com.gadatiaamaan.thermaroute.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportTest {

    private static final String HASH = "9f2c".repeat(16);

    static Facts facts() {
        Map<String, Object> shipment = new LinkedHashMap<>();
        shipment.put("id", "R1-007");
        shipment.put("product", "Insulin pens");
        shipment.put("labelRange", "2 to 8 °C");
        shipment.put("hardLimits", "0 to 30 °C");
        shipment.put("container", "Passive box, 48 hours");
        shipment.put("shipper", "Northfield Biologics");
        shipment.put("consignee", "Lakeside Pharmacy Services");
        shipment.put("from", "PHX");
        shipment.put("to", "ORD");
        shipment.put("valueUsd", 182000);
        shipment.put("handedOver", "2024-07-19T15:20:00Z");
        shipment.put("due", "2024-07-20T03:00:00Z");
        shipment.put("delivered", "2024-07-20T02:41:00Z");
        shipment.put("status", "DELIVERED");
        shipment.put("budgetMinutes", 1440);
        shipment.put("ruined", false);
        Map<String, Object> flight = new LinkedHashMap<>(Map.of("flight", "AA 2287", "from", "PHX", "to", "ORD",
                "departed", "2024-07-19T18:47:00Z", "minutesLateLeaving", 32));
        flight.put("arrived", "2024-07-19T22:58:00Z");
        flight.put("minutesLateArriving", 21);
        Map<String, Object> excursion = new LinkedHashMap<>();
        excursion.put("started", "2024-07-19T18:15:00Z");
        excursion.put("direction", "ABOVE");
        excursion.put("firstTemperature", 8.2);
        excursion.put("place", "AIRCRAFT_GROUND");
        excursion.put("airport", "PHX");
        excursion.put("outsideTemperature", 39.1);
        excursion.put("ended", "2024-07-19T19:20:00Z");
        excursion.put("minutes", 65);
        excursion.put("peakTemperature", 9.4);
        return new Facts(shipment, Map.of("excursions", 1, "minutesOutOfRange", 65.0, "flights", 1, "alerts", 1, "actions", 1),
                List.of(flight), List.of(excursion), Map.of(), List.of(),
                List.of(Map.of("kind", "EXCURSION", "severity", "HIGH", "message", "Insulin pens is at 8.2 °C.",
                        "opened", "2024-07-19T18:15:00Z", "lastWith", "Station agent at PHX",
                        "acknowledgedBy", "J. Ortiz", "acknowledged", "2024-07-19T18:22:00Z")),
                List.of(Map.of("action", "Hold in cool rooms", "by", "THERMAROUTE", "at", "2024-07-19T17:30:00Z",
                        "chanceRuinedBefore", 0.31, "chanceRuinedAfter", 0.08)),
                Map.of(), Map.of("entries", 24, "intact", true, "latestHash", HASH));
    }

    @Test
    void theTemplateReportPassesTheFactCheck() {
        String report = new TemplateReportWriter().write(facts());
        assertThat(report).contains("AA 2287", "19 Jul 2024 18:15 UTC", "65 minutes in all", HASH, "31%", "8%");
        FactCheck.Result result = FactCheck.check(report, facts());
        assertThat(result.problems()).isEmpty();
        assertThat(result.numbersChecked()).isGreaterThan(20);
    }

    @Test
    void catchesANumberThatIsNotInTheFacts() {
        var result = FactCheck.check("The product was out of range for 95 minutes.", facts());
        assertThat(result.passed()).isFalse();
        assertThat(result.problems()).anyMatch(p -> p.contains("95"));
    }

    @Test
    void catchesAMadeUpFlightTimeOrAirport() {
        assertThat(FactCheck.check("It flew on UA 512.", facts()).problems()).anyMatch(p -> p.contains("UA 512"));
        assertThat(FactCheck.check("It left at 14:40 UTC.", facts()).problems()).anyMatch(p -> p.contains("14:40"));
        assertThat(FactCheck.check("It was rerouted through DEN.", facts()).problems()).anyMatch(p -> p.contains("DEN"));
    }

    @Test
    void catchesAWrongHash() {
        var result = FactCheck.check("The latest hash is " + "0a".repeat(32) + ".", facts());
        assertThat(result.problems()).anyMatch(p -> p.contains("hash"));
    }

    @Test
    void acceptsTheFactsInOtherWords() {
        var result = FactCheck.check("""
                Insulin pens from PHX to ORD went above 8 °C for 65 minutes on 19 Jul 2024, from 18:15 to 19:20 UTC,
                while waiting in the aircraft at PHX in 39.1 °C heat. It peaked at 9.4 °C. AA 2287 left 32 minutes
                late. The forecast chance of ruin fell from 31% to 8% after the hold.
                """, facts());
        assertThat(result.problems()).isEmpty();
    }
}
