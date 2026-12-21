package com.gadatiaamaan.thermaroute.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.thermal.Place;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class JourneyTest {

    private static final Instant TENDERED = Instant.parse("2024-07-19T12:00:00Z");
    private static final Instant SCHEDULED = Instant.parse("2024-07-19T16:00:00Z");

    private static LegTimes leg(String from, String to, Instant scheduled, long minutesLate, long minutesFlying) {
        Instant departure = scheduled.plus(Duration.ofMinutes(minutesLate));
        return new LegTimes(from + to, from, to, scheduled, departure, departure.plus(Duration.ofMinutes(minutesFlying)));
    }

    private static Journey of(List<LegTimes> legs, boolean hold) {
        return Journey.of(TENDERED, "DFW", legs, airport -> !airport.equals("RDU"), airport -> hold);
    }

    private static Duration timeIn(Journey journey, Place place) {
        return journey.segments().stream().filter(s -> s.place() == place && !s.to().equals(Instant.MAX))
                .map(s -> Duration.between(s.from(), s.to())).reduce(Duration.ZERO, Duration::plus);
    }

    @Test
    void anOnTimeFlight() {
        Journey journey = of(List.of(leg("DFW", "ORD", SCHEDULED, 0, 150)), false);
        assertThat(journey.segments()).extracting(Segment::place).containsExactly(
                Place.COOL_ROOM, Place.RAMP, Place.AIRCRAFT_GROUND, Place.IN_FLIGHT, Place.RAMP, Place.COOL_ROOM,
                Place.DELIVERED);
        assertThat(journey.at(SCHEDULED.minus(Duration.ofMinutes(30))).place()).isEqualTo(Place.RAMP);
        assertThat(timeIn(journey, Place.RAMP)).isEqualTo(Handling.ON_APRON.plus(Handling.UNLOADING));
        assertThat(timeIn(journey, Place.AIRCRAFT_GROUND)).isEqualTo(Duration.ofMinutes(20));
        assertThat(journey.delivered()).isEqualTo(SCHEDULED.plus(Duration.ofMinutes(150 + 40 + 60)));
    }

    @Test
    void aShortDelayCatchesTheCargoInThePlane() {
        Journey journey = of(List.of(leg("DFW", "ORD", SCHEDULED, 30, 150)), false);
        assertThat(timeIn(journey, Place.AIRCRAFT_GROUND)).isEqualTo(Duration.ofMinutes(50));
    }

    @Test
    void theCargoStaysInsideForTheKnownPartOfALongDelay() {
        Journey journey = of(List.of(leg("DFW", "ORD", SCHEDULED, 240, 150)), false);
        assertThat(timeIn(journey, Place.RAMP)).isEqualTo(Handling.ON_APRON.plus(Handling.UNLOADING));
        // At most two and a half hours of the delay is spent in the plane, on top of the usual 20 minutes.
        assertThat(timeIn(journey, Place.AIRCRAFT_GROUND)).isEqualTo(Duration.ofMinutes(170));
    }

    @Test
    void aCoolRoomHoldShortensTheTimeOutside() {
        Journey normal = of(List.of(leg("DFW", "ORD", SCHEDULED, 30, 150)), false);
        Journey held = of(List.of(leg("DFW", "ORD", SCHEDULED, 30, 150)), true);
        assertThat(timeIn(held, Place.RAMP).plus(timeIn(held, Place.AIRCRAFT_GROUND)))
                .isLessThan(timeIn(normal, Place.RAMP).plus(timeIn(normal, Place.AIRCRAFT_GROUND)));
        assertThat(timeIn(held, Place.AIRCRAFT_GROUND)).isEqualTo(Duration.ofMinutes(20));
    }

    @Test
    void aConnectionWaitsInside() {
        Journey journey = of(List.of(leg("DFW", "ORD", SCHEDULED, 0, 120),
                leg("ORD", "BOS", SCHEDULED.plus(Duration.ofHours(4)), 0, 140)), false);
        assertThat(journey.segments()).extracting(Segment::place).containsExactly(
                Place.COOL_ROOM, Place.RAMP, Place.AIRCRAFT_GROUND, Place.IN_FLIGHT,
                Place.RAMP, Place.COOL_ROOM, Place.RAMP, Place.AIRCRAFT_GROUND, Place.IN_FLIGHT,
                Place.RAMP, Place.COOL_ROOM, Place.DELIVERED);
        assertThat(journey.segments().get(5).airport()).isEqualTo("ORD");
    }

    @Test
    void aTightConnectionStaysOnTheApron() {
        Journey journey = of(List.of(leg("DFW", "ORD", SCHEDULED, 0, 120),
                leg("ORD", "BOS", SCHEDULED.plus(Duration.ofMinutes(120 + 70)), 0, 140)), false);
        assertThat(journey.segments()).extracting(Segment::place).containsSubsequence(
                Place.IN_FLIGHT, Place.RAMP, Place.AIRCRAFT_GROUND, Place.IN_FLIGHT);
    }

    @Test
    void anAirportWithoutACoolRoomUsesTheWarehouse() {
        Journey journey = Journey.of(TENDERED, "RDU", List.of(leg("RDU", "ORD", SCHEDULED, 0, 120)),
                airport -> !airport.equals("RDU"), airport -> true);
        assertThat(journey.segments().getFirst().place()).isEqualTo(Place.WAREHOUSE);
        // No cool room to hold in, so the hold makes no difference there.
        assertThat(journey.at(SCHEDULED.minus(Duration.ofMinutes(60))).place()).isEqualTo(Place.RAMP);
    }
}
