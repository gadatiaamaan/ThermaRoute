package com.gadatiaamaan.thermaroute.world;

import com.gadatiaamaan.thermaroute.delays.AirportState;
import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.delays.Distribution;
import com.gadatiaamaan.thermaroute.flights.Flight;
import com.gadatiaamaan.thermaroute.reference.Airports;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Gives scheduled flights an outcome, for running on today's date, where nobody knows yet how the flights will go.
 * Each flight's delay is drawn from the delay model for how its airport is running now, plus any FAA hold on its
 * destination. The same flight always gets the same outcome.
 */
public final class SampledOutcomes {

    private SampledOutcomes() {
    }

    public static List<Flight> apply(List<Flight> scheduled, DelayModel model, AirportState state, Airports airports,
                                     Instant now, long seed) {
        List<Flight> result = new ArrayList<>(scheduled.size());
        for (Flight flight : scheduled) {
            var random = new SplittableRandom(seed ^ flight.id().hashCode() * 0x9E3779B97F4A7C15L);
            var zone = airports.get(flight.origin()).timeZone();
            int running = state.running(flight.origin(), now);
            Distribution delays = model.sameDay(flight.origin(), flight.carrier(), flight.scheduledDeparture(), zone,
                    running, false);
            double late = delays.draw(random);
            if (late < 0) {
                result.add(new Flight(flight.carrier(), flight.number(), flight.origin(), flight.destination(),
                        flight.scheduledDeparture(), flight.scheduledArrival(), null, null, true, false));
                continue;
            }
            Duration held = state.heldFor(flight.destination(), now);
            boolean soon = Duration.between(now, flight.scheduledDeparture()).compareTo(Duration.ofHours(3)) < 0;
            long minutes = Math.round(Math.max(late, soon ? held.toMinutes() : 0));
            double gained = model.route(flight.origin(), flight.destination())
                    .map(r -> r.gainedInAir() + r.gainedInAirSpread() * random.nextGaussian() * 0.5).orElse(0.0);
            Instant departure = flight.scheduledDeparture().plus(Duration.ofMinutes(minutes));
            Instant arrival = flight.scheduledArrival().plus(Duration.ofMinutes(minutes + Math.round(Math.max(-30, gained))));
            result.add(new Flight(flight.carrier(), flight.number(), flight.origin(), flight.destination(),
                    flight.scheduledDeparture(), flight.scheduledArrival(), departure, arrival, false, false));
        }
        return result;
    }
}
