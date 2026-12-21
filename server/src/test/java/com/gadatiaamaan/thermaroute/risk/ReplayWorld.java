package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.delays.RecordedAirportState;
import com.gadatiaamaan.thermaroute.flights.IndexedFlights;
import com.gadatiaamaan.thermaroute.flights.RecordedFlights;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.RecordedWeather;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import com.gadatiaamaan.thermaroute.world.World;
import java.time.Instant;

/** The real world of a replayed day, for tests. */
public final class ReplayWorld {

    private static final Airports AIRPORTS = Airports.load();
    private static final DelayModel DELAYS = DelayModel.load();
    private static final TypicalWeather TYPICAL = new TypicalWeather(AIRPORTS);

    private ReplayWorld() {
    }

    public static World of(String day) {
        IndexedFlights flights = RecordedFlights.load(day);
        return new World(day, Instant.parse(day + "T04:00:00Z"), flights, new RecordedWeather(day, TYPICAL),
                new RecordedAirportState(flights, DELAYS), AIRPORTS, DELAYS, TYPICAL);
    }
}
