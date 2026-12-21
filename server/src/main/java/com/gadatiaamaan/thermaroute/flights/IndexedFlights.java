package com.gadatiaamaan.thermaroute.flights;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A set of flights, indexed by departure airport and by id. */
public class IndexedFlights implements FlightBoard {

    private final List<Flight> all;
    private final Map<String, List<Flight>> byOrigin = new HashMap<>();
    private final Map<String, Flight> byId = new HashMap<>();

    public IndexedFlights(Collection<Flight> flights) {
        this.all = flights.stream().sorted(Comparator.comparing(Flight::scheduledDeparture)).toList();
        for (Flight flight : all) {
            byOrigin.computeIfAbsent(flight.origin(), key -> new ArrayList<>()).add(flight);
            byId.put(flight.id(), flight);
        }
    }

    @Override
    public List<Flight> departing(String origin, Instant from, Instant to) {
        List<Flight> flights = byOrigin.getOrDefault(origin, List.of());
        int start = firstAtOrAfter(flights, from);
        List<Flight> result = new ArrayList<>();
        for (int i = start; i < flights.size() && flights.get(i).scheduledDeparture().isBefore(to); i++) {
            result.add(flights.get(i));
        }
        return result;
    }

    @Override
    public Optional<Flight> find(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public List<Flight> all() {
        return all;
    }

    private static int firstAtOrAfter(List<Flight> flights, Instant when) {
        int lo = 0;
        int hi = flights.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (flights.get(mid).scheduledDeparture().isBefore(when)) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }
}
