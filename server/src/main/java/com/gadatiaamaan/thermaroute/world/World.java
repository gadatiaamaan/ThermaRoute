package com.gadatiaamaan.thermaroute.world;

import com.gadatiaamaan.thermaroute.delays.AirportState;
import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.flights.FlightBoard;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import com.gadatiaamaan.thermaroute.weather.WeatherSource;
import java.time.Instant;

/**
 * Everything about one simulated day: its flights with what happened to them, its weather, and how its airports
 * were running.
 *
 * @param day the first moment of the day, used to place shipments in it
 */
public record World(String scenario, Instant day, FlightBoard flights, WeatherSource weather,
                    AirportState airportState, Airports airports, DelayModel delays, TypicalWeather typical) {

    public boolean coolRoom(String airport) {
        return airports.get(airport).coolRoom();
    }
}
