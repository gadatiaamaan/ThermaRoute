package com.gadatiaamaan.thermaroute.config;

import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.delays.FaaStatusClient;
import com.gadatiaamaan.thermaroute.delays.LiveAirportState;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.trends.RouteRisk;
import com.gadatiaamaan.thermaroute.weather.AviationWeatherClient;
import com.gadatiaamaan.thermaroute.weather.LiveWeather;
import com.gadatiaamaan.thermaroute.weather.TypicalWeather;
import com.gadatiaamaan.thermaroute.world.Worlds;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The data and models, loaded once. */
@Configuration
public class AppConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    Airports airports() {
        return Airports.load();
    }

    @Bean
    DelayModel delayModel() {
        return DelayModel.load();
    }

    @Bean
    TypicalWeather typicalWeather(Airports airports) {
        return new TypicalWeather(airports);
    }

    @Bean
    LiveWeather liveWeather(ThermaRouteProperties props, TypicalWeather typical, Airports airports, Clock clock) {
        var client = new AviationWeatherClient(props.sources().aviationWeather(), props.sources().timeout());
        return new LiveWeather(client, typical, airports, clock);
    }

    @Bean
    LiveAirportState liveAirportState(ThermaRouteProperties props, Clock clock) {
        return new LiveAirportState(new FaaStatusClient(props.sources().faa(), props.sources().timeout()), clock);
    }

    @Bean
    RouteRisk routeRisk(Airports airports, DelayModel delays, TypicalWeather typical) {
        return new RouteRisk(airports, delays, typical);
    }

    @Bean
    Worlds worlds(Airports airports, DelayModel delays, TypicalWeather typical, LiveWeather live,
                  LiveAirportState state, Clock clock) {
        return new Worlds(airports, delays, typical, live, state, clock);
    }
}
