package com.gadatiaamaan.thermaroute.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.risk.Picture.KnownLeg;
import com.gadatiaamaan.thermaroute.simulation.LegStatus;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ForecasterTest {

    private static World july19;
    private static Forecaster forecaster;

    @BeforeAll
    static void load() {
        july19 = ReplayWorld.of("2024-07-19");
        forecaster = new Forecaster(july19, 300);
    }

    /** The first flight from an airport leaving in the window that wasn't cancelled. */
    private static Flight firstFlight(String origin, String from, String to) {
        return july19.flights().departing(origin, Instant.parse(from), Instant.parse(to)).stream()
                .filter(f -> !f.cancelled()).findFirst().orElseThrow();
    }

    private static Picture booked(Product product, ContainerType container, Flight flight, Instant now) {
        Instant tendered = flight.scheduledDeparture().minus(Duration.ofHours(3));
        KnownLeg leg = new KnownLeg(flight.id(), flight.origin(), flight.destination(), flight.scheduledDeparture(),
                flight.scheduledArrival(), LegStatus.PLANNED, null, null);
        return new Picture("T-1", product, container, tendered, flight.origin(), flight.destination(), List.of(leg),
                Set.of(), ThermalModel.packed(container), now, 0, false, false,
                july19.coolRoom(flight.origin()) ? Place.COOL_ROOM : Place.WAREHOUSE, flight.origin());
    }

    @Test
    void theSameSeedGivesTheSameForecast() {
        Flight flight = firstFlight("DFW", "2024-07-19T20:00:00Z", "2024-07-19T23:00:00Z");
        Picture picture = booked(Products.TABLETS, Containers.BLANKET, flight, flight.scheduledDeparture().minus(Duration.ofHours(3)));
        Forecast a = forecaster.forecast(picture, picture.estimateAt(), 42);
        Forecast b = forecaster.forecast(picture, picture.estimateAt(), 42);
        assertThat(b).isEqualTo(a);
        assertThat(a.chanceRuined()).isBetween(0.0, 1.0);
        assertThat(a.arrivalLate()).isAfterOrEqualTo(a.arrivalMedian());
    }

    @Test
    void aPhoenixAfternoonKeepsMedicineOutOfRangeLongerThanTheEarlyMorning() {
        // Phoenix never fell below 33 °C that day, even before dawn, so a thermal blanket leaves its range at any
        // hour. But the afternoon keeps it out much longer.
        Flight morning = firstFlight("PHX", "2024-07-19T12:00:00Z", "2024-07-19T13:00:00Z");
        Flight afternoon = firstFlight("PHX", "2024-07-19T21:00:00Z", "2024-07-19T23:00:00Z");
        Picture early = booked(Products.TABLETS, Containers.BLANKET, morning, morning.scheduledDeparture().minus(Duration.ofHours(3)));
        Picture late = booked(Products.TABLETS, Containers.BLANKET, afternoon, afternoon.scheduledDeparture().minus(Duration.ofHours(3)));
        Forecast cool = forecaster.forecast(early, early.estimateAt(), 1);
        Forecast hot = forecaster.forecast(late, late.estimateAt(), 1);
        assertThat(cool.chanceExcursion()).isEqualTo(1.0);
        assertThat(hot.minutesOutMedian()).isGreaterThan(cool.minutesOutMedian());
        assertThat(hot.causes()).isNotEmpty();
        assertThat(hot.causes().getFirst().airport()).isEqualTo("PHX");
    }

    @Test
    void neverSeesHowAFlightTurnedOut() {
        // A flight that really left hours late: before it leaves, the forecast can only expect what the delay model
        // expects for it, not the real delay.
        Flight late = july19.flights().all().stream()
                .filter(f -> !f.cancelled() && f.minutesLate() >= 240 && f.origin().equals("ATL")).findFirst().orElseThrow();
        Instant now = late.scheduledDeparture().minus(Duration.ofHours(3));
        Picture picture = booked(Products.INSULIN, Containers.BOX_96, late, now);
        Forecast forecast = forecaster.forecast(picture, now, 5);
        assertThat(forecast.arrivalMedian()).isBefore(late.arrival());
    }

    @Test
    void aShipmentAlreadyRuinedStaysRuined() {
        Flight flight = firstFlight("DFW", "2024-07-19T20:00:00Z", "2024-07-19T23:00:00Z");
        Picture base = booked(Products.VACCINE, Containers.BOX_48, flight, flight.scheduledDeparture().minus(Duration.ofHours(3)));
        Picture ruined = new Picture(base.shipmentId(), base.product(), base.container(), base.tenderedAt(), base.origin(),
                base.destination(), base.legs(), base.holds(), base.estimate(), base.estimateAt(), 300, true, false,
                base.place(), base.airport());
        assertThat(forecaster.forecast(ruined, base.estimateAt(), 1).level()).isEqualTo(RiskLevel.RUINED);
    }

    @Test
    void holdingInACoolRoomHelpsABlanketOnAHotAfternoon() {
        Flight afternoon = firstFlight("DFW", "2024-07-19T20:00:00Z", "2024-07-19T22:00:00Z");
        Picture picture = booked(Products.TABLETS, Containers.BLANKET, afternoon, afternoon.scheduledDeparture().minus(Duration.ofHours(3)));
        Forecast keep = forecaster.forecast(picture, picture.estimateAt(), 9);
        Forecast held = forecaster.forecast(picture.withHolds(Set.of("DFW")), picture.estimateAt(), 9);
        assertThat(held.minutesOutMedian()).isLessThanOrEqualTo(keep.minutesOutMedian());
        assertThat(held.chanceRuined()).isLessThanOrEqualTo(keep.chanceRuined());
    }

    @Test
    void optionsAreForecastTheSameWayAndOneIsRecommended() {
        Flight afternoon = firstFlight("DFW", "2024-07-19T20:00:00Z", "2024-07-19T22:00:00Z");
        Picture picture = booked(Products.TABLETS, Containers.BLANKET, afternoon, afternoon.scheduledDeparture().minus(Duration.ofHours(3)));
        List<Option> options = new OptionFinder(july19, forecaster).options(picture, picture.estimateAt(), 3);
        assertThat(options.getFirst().kind()).isEqualTo(Option.Kind.KEEP);
        assertThat(options).filteredOn(Option::recommended).hasSize(1);
        assertThat(options).extracting(Option::kind).contains(Option.Kind.HOLD, Option.Kind.REBOOK);
        assertThat(options).filteredOn(o -> o.kind() == Option.Kind.REBOOK)
                .allSatisfy(o -> assertThat(o.flights()).isNotEmpty());
    }

    @Test
    void aShipmentRuinedByTheColdIsBlamedOnWhereItGotCold() {
        // Tablets in a blanket from Raleigh to Chicago in the January cold snap. They cool in Raleigh's warehouse
        // and on Chicago's ramp, and are then taken into a room kept at 20 °C, where they may still cross their
        // 2 °C limit before they warm up. The warm room is never to blame.
        World january = ReplayWorld.of("2024-01-16");
        Flight flight = january.flights().departing("RDU", Instant.parse("2024-01-16T15:00:00Z"),
                Instant.parse("2024-01-16T16:00:00Z")).stream()
                .filter(f -> f.destination().equals("ORD") && !f.cancelled()).findFirst().orElseThrow();
        Instant tendered = flight.scheduledDeparture().minus(Duration.ofHours(3));
        KnownLeg leg = new KnownLeg(flight.id(), flight.origin(), flight.destination(), flight.scheduledDeparture(),
                flight.scheduledArrival(), LegStatus.PLANNED, null, null);
        Picture picture = new Picture("T-1", Products.TABLETS, Containers.BLANKET, tendered, "RDU", "ORD", List.of(leg),
                Set.of(), ThermalModel.packed(Containers.BLANKET), tendered, 0, false, false,
                january.coolRoom("RDU") ? Place.COOL_ROOM : Place.WAREHOUSE, "RDU");
        Forecast forecast = new Forecaster(january, 300).forecast(picture, tendered, 7);
        assertThat(forecast.chanceRuined()).isGreaterThan(0.1);
        assertThat(forecast.causes()).isNotEmpty();
        assertThat(forecast.causes()).noneMatch(c -> c.place().equals("COOL_ROOM") || c.place().equals("IN_FLIGHT"));
    }
}
