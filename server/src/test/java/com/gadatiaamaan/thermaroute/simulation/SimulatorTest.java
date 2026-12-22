package com.gadatiaamaan.thermaroute.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.flights.IndexedFlights;
import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.ThermalModel;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import com.gadatiaamaan.thermaroute.weather.Conditions;
import com.gadatiaamaan.thermaroute.weather.Conditions.Source;
import com.gadatiaamaan.thermaroute.weather.WeatherSource;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SimulatorTest {

    private static final Instant TENDERED = Instant.parse("2024-07-19T12:00:00Z");
    private static final Airports AIRPORTS = Airports.load();

    /** Records what the simulation sends. */
    private static final class Recorded implements Output {
        final List<Reading> readings = new ArrayList<>();
        final List<ShipmentEvent> events = new ArrayList<>();

        @Override
        public void reading(Reading reading) {
            readings.add(reading);
        }

        @Override
        public void event(ShipmentEvent event) {
            events.add(event);
        }

        List<EventKind> kinds() {
            return events.stream().map(ShipmentEvent::kind).toList();
        }
    }

    private static WeatherSource constant(double temperature) {
        return new WeatherSource() {
            @Override
            public Conditions at(String airport, Instant when) {
                return new Conditions(temperature, 1.0, false, Source.RECORDED);
            }

            @Override
            public boolean thunderBetween(String airport, Instant from, Instant to) {
                return false;
            }
        };
    }

    private static Flight flight(String number, String from, String to, String scheduled, int minutes, Integer late) {
        Instant departure = Instant.parse(scheduled);
        Instant arrival = departure.plus(Duration.ofMinutes(minutes));
        if (late == null) {
            return new Flight("AA", number, from, to, departure, arrival, null, null, true, false);
        }
        return new Flight("AA", number, from, to, departure, arrival, departure.plus(Duration.ofMinutes(late)),
                arrival.plus(Duration.ofMinutes(late)), false, false);
    }

    private static World world(double temperature, Flight... flights) {
        return new World("test", TENDERED, new IndexedFlights(List.of(flights)), constant(temperature), null,
                AIRPORTS, null, null);
    }

    private static SimShipment shipment(String tracker, Flight... legs) {
        SimShipment s = new SimShipment();
        s.id = "R1-001";
        s.runId = 1;
        s.number = 1;
        s.product = Products.VACCINE;
        s.container = Containers.BOX_48;
        s.origin = legs[0].origin();
        s.destination = legs[legs.length - 1].destination();
        s.tracker = tracker;
        s.tenderedAt = TENDERED;
        s.dueAt = TENDERED.plus(Duration.ofHours(12));
        for (int i = 0; i < legs.length; i++) {
            s.legs.add(Leg.of(i + 1, legs[i], "PLAN"));
        }
        TrueState state = new TrueState();
        state.unit = Unit.NOMINAL;
        state.container = ThermalModel.packed(s.container);
        state.steppedTo = TENDERED;
        state.nextReading = TENDERED;
        state.place = Place.COOL_ROOM;
        state.airport = s.origin;
        s.state = state;
        return s;
    }

    @Test
    void anOnTimeTripFromHandoverToDelivery() {
        Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 0);
        SimShipment s = shipment("LIVE", f);
        var out = new Recorded();
        new Simulator(world(20, f)).advance(s, TENDERED.plus(Duration.ofHours(12)), out);

        assertThat(out.kinds()).containsExactly(EventKind.MOVED, EventKind.MOVED, EventKind.DEPARTED,
                EventKind.ARRIVED, EventKind.MOVED, EventKind.DELIVERED);
        assertThat(s.state.delivered).isTrue();
        assertThat(s.legs.getFirst().status).isEqualTo(LegStatus.ARRIVED);
        // Handover 12:00, delivered at 16:00 + 150 + 40 + 60 minutes = 20:10, one reading every five minutes.
        assertThat(out.events.getLast().at()).isEqualTo(Instant.parse("2024-07-19T20:10:00Z"));
        assertThat(out.readings.stream().map(Reading::sequence).distinct().count()).isEqualTo(8 * 12 + 2 + 1);
        assertThat(out.readings.getLast().last()).isTrue();
    }

    @Test
    void readingsComeInSequenceApartFromAFewRepeatsAndSwaps() {
        Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 0);
        SimShipment s = shipment("LIVE", f);
        var out = new Recorded();
        new Simulator(world(20, f)).advance(s, TENDERED.plus(Duration.ofHours(12)), out);
        long sequences = out.readings.stream().mapToLong(Reading::sequence).max().orElseThrow();
        assertThat(out.readings.stream().map(Reading::sequence).distinct().count()).isEqualTo(sequences);
    }

    @Test
    void aTrackerThatGoesQuietInFlightSendsEverythingAfterLanding() {
        Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 0);
        SimShipment s = shipment("BUFFERS_IN_FLIGHT", f);
        var out = new Recorded();
        new Simulator(world(20, f)).advance(s, Instant.parse("2024-07-19T17:00:00Z"), out);
        assertThat(out.readings).noneMatch(r -> r.place().equals("IN_FLIGHT"));
        assertThat(s.state.buffer).isNotEmpty();
        new Simulator(world(20, f)).advance(s, Instant.parse("2024-07-19T18:40:00Z"), out);
        assertThat(out.readings).anyMatch(r -> r.place().equals("IN_FLIGHT"));
        assertThat(s.state.buffer).isEmpty();
    }

    @Test
    void aReadingSentLateIsNeverMoreThanOnePlaceOutOfOrder() {
        // One reading in a hundred is sent late. Across many trips, some of those are taken just before take-off by
        // trackers that keep their readings in flight; they must still arrive next to their neighbours.
        int late = 0;
        for (int n = 1; n <= 3000; n++) {
            Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 0);
            SimShipment s = shipment(n % 2 == 0 ? "LIVE" : "BUFFERS_IN_FLIGHT", f);
            s.id = "R1-%04d".formatted(n);
            var out = new Recorded();
            new Simulator(world(20, f)).advance(s, TENDERED.plus(Duration.ofHours(12)), out);
            long highest = 0;
            for (Reading r : out.readings) {
                assertThat(r.sequence()).as(s.id).isGreaterThanOrEqualTo(highest - 1);
                if (r.sequence() < highest) {
                    late++;
                }
                highest = Math.max(highest, r.sequence());
            }
        }
        assertThat(late).isPositive();
    }

    @Test
    void theAirlineRebooksACancelledFlight() {
        Flight cancelled = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, null);
        Flight later = flight("2", "DFW", "ORD", "2024-07-19T19:00:00Z", 150, 20);
        SimShipment s = shipment("LIVE", cancelled);
        var out = new Recorded();
        new Simulator(world(20, cancelled, later)).advance(s, TENDERED.plus(Duration.ofHours(14)), out);

        assertThat(out.kinds()).containsSubsequence(EventKind.FLIGHT_CANCELLED, EventKind.REBOOKED,
                EventKind.DEPARTED, EventKind.ARRIVED, EventKind.DELIVERED);
        // Known two hours before it was due to leave.
        assertThat(out.events.stream().filter(e -> e.kind() == EventKind.FLIGHT_CANCELLED).findFirst().orElseThrow().at())
                .isEqualTo(Instant.parse("2024-07-19T14:00:00Z"));
        assertThat(s.legs).extracting(leg -> leg.status).containsExactly(LegStatus.CANCELLED, LegStatus.ARRIVED);
        assertThat(s.legs.get(1).addedBy).isEqualTo("AIRLINE");
    }

    @Test
    void aMissedConnectionIsRebooked() {
        Flight first = flight("1", "IND", "ATL", "2024-07-19T16:00:00Z", 90, 120);
        Flight connection = flight("2", "ATL", "RDU", "2024-07-19T19:00:00Z", 70, 0);
        Flight next = flight("3", "ATL", "RDU", "2024-07-19T22:00:00Z", 70, 0);
        SimShipment s = shipment("LIVE", first, connection);
        var out = new Recorded();
        new Simulator(world(20, first, connection, next)).advance(s, TENDERED.plus(Duration.ofHours(16)), out);

        // The first flight lands at 19:30, after the connection left at 19:00.
        assertThat(out.kinds()).containsSubsequence(EventKind.ARRIVED, EventKind.CONNECTION_MISSED,
                EventKind.REBOOKED, EventKind.DEPARTED, EventKind.ARRIVED, EventKind.DELIVERED);
        assertThat(s.legs).extracting(leg -> leg.status)
                .containsExactly(LegStatus.ARRIVED, LegStatus.MISSED, LegStatus.ARRIVED);
    }

    @Test
    void aHotApronWarmsTheBoxButItsPacksHoldItInRange() {
        Flight f = flight("1", "PHX", "ORD", "2024-07-19T20:00:00Z", 180, 40);
        SimShipment s = shipment("LIVE", f);
        var out = new Recorded();
        new Simulator(world(44, f)).advance(s, TENDERED.plus(Duration.ofHours(14)), out);
        assertThat(s.state.container.melted()).isGreaterThan(Containers.BOX_48.startMelted());
        assertThat(out.readings).allSatisfy(r -> assertThat(r.temperature()).isBetween(4.0, 6.0));
    }

    @Test
    void steppingInUnevenStepsGivesTheSameWorldAsOneBigStep() {
        Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 30);
        SimShipment once = shipment("LIVE", f);
        SimShipment many = shipment("LIVE", f);
        var a = new Recorded();
        var b = new Recorded();
        new Simulator(world(35, f)).advance(once, TENDERED.plus(Duration.ofHours(10)), a);
        var simulator = new Simulator(world(35, f));
        for (Instant t = TENDERED; t.isBefore(TENDERED.plus(Duration.ofHours(10))); t = t.plusSeconds(17)) {
            simulator.advance(many, t, b);
        }
        simulator.advance(many, TENDERED.plus(Duration.ofHours(10)), b);
        // The same world however it is stepped: the same events, and the same readings to the last digit.
        assertThat(b.kinds()).isEqualTo(a.kinds());
        assertThat(b.readings).isEqualTo(a.readings);
        assertThat(many.state.container).isEqualTo(once.state.container);
    }

    @Test
    void theSameShipmentInAnotherRunHasTheSameTracker() {
        // A replayed day, or the same day under the other policy, gives a run a new number, and its shipments new
        // ids. Their trackers still measure, delay and repeat readings the same way.
        Flight f = flight("1", "DFW", "ORD", "2024-07-19T16:00:00Z", 150, 30);
        SimShipment first = shipment("LIVE", f);
        SimShipment again = shipment("LIVE", f);
        again.id = "R7-001";
        again.runId = 7;
        var a = new Recorded();
        var b = new Recorded();
        new Simulator(world(35, f)).advance(first, TENDERED.plus(Duration.ofHours(10)), a);
        new Simulator(world(35, f)).advance(again, TENDERED.plus(Duration.ofHours(10)), b);
        assertThat(b.readings).extracting(Reading::sequence, Reading::at, Reading::temperature, Reading::outside)
                .isEqualTo(a.readings.stream().map(r -> tuple(r.sequence(), r.at(), r.temperature(),
                        r.outside())).toList());
    }
}
