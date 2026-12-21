package com.gadatiaamaan.thermaroute.routing;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.flights.IndexedFlights;
import com.gadatiaamaan.thermaroute.flights.RecordedFlights;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RouteFinderTest {

    private static IndexedFlights july19;

    @BeforeAll
    static void load() {
        july19 = RecordedFlights.load("2024-07-19");
    }

    private static Flight flight(String id, String from, String to, String departs, int minutes) {
        Instant departure = Instant.parse(departs);
        return new Flight("XX", id, from, to, departure, departure.plus(Duration.ofMinutes(minutes)), departure,
                departure.plus(Duration.ofMinutes(minutes)), false, false);
    }

    @Test
    void findsNonstopAndOneStopFlightsEarliestArrivalFirst() {
        var board = new IndexedFlights(List.of(
                flight("1", "IND", "RDU", "2024-07-19T20:00:00Z", 100),
                flight("2", "IND", "ATL", "2024-07-19T13:00:00Z", 90),
                // Two hours after the IND flight lands in Atlanta.
                flight("3", "ATL", "RDU", "2024-07-19T16:30:00Z", 70)));
        var finder = new RouteFinder(board);
        List<Itinerary> found = finder.find("IND", "RDU", Instant.parse("2024-07-19T12:00:00Z"),
                Instant.parse("2024-07-19T12:00:00Z"), 5, f -> true);
        assertThat(found).extracting(Itinerary::describe)
                .containsExactly("XX 2 IND-ATL, XX 3 ATL-RDU", "XX 1 IND-RDU");
    }

    @Test
    void leavesOutConnectionsTooTightForCargo() {
        var board = new IndexedFlights(List.of(
                flight("2", "IND", "ATL", "2024-07-19T13:00:00Z", 90),
                flight("5", "ATL", "RDU", "2024-07-19T15:00:00Z", 70)));
        List<Itinerary> found = new RouteFinder(board).find("IND", "RDU", Instant.parse("2024-07-19T12:00:00Z"),
                Instant.parse("2024-07-19T12:00:00Z"), 5, f -> true);
        // Lands 14:30, leaves 15:00: only 30 minutes.
        assertThat(found).isEmpty();
    }

    @Test
    void leavesOutCancellationsOnceTheyAreAnnounced() {
        Flight cancelled = new Flight("XX", "9", "IND", "RDU", Instant.parse("2024-07-19T16:00:00Z"),
                Instant.parse("2024-07-19T17:40:00Z"), null, null, true, false);
        var finder = new RouteFinder(new IndexedFlights(List.of(cancelled)));
        assertThat(finder.find("IND", "RDU", Instant.parse("2024-07-19T12:00:00Z"), Instant.parse("2024-07-19T12:00:00Z"), 5, f -> true))
                .hasSize(1);
        assertThat(finder.find("IND", "RDU", Instant.parse("2024-07-19T12:00:00Z"), Instant.parse("2024-07-19T14:30:00Z"), 5, f -> true))
                .isEmpty();
    }

    @Test
    void findsRealFlightsOnTheReplayedDay() {
        List<Itinerary> found = new RouteFinder(july19).find("IND", "PHX", Instant.parse("2024-07-19T12:00:00Z"),
                Instant.parse("2024-07-19T12:00:00Z"), 3, f -> true);
        assertThat(found).isNotEmpty();
        assertThat(found).allSatisfy(itinerary -> {
            assertThat(itinerary.first().origin()).isEqualTo("IND");
            assertThat(itinerary.last().destination()).isEqualTo("PHX");
        });
    }
}
