package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.delays.DelayModel;
import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.reference.Airport;
import com.gadatiaamaan.thermaroute.reference.Airports;
import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.run.Leadership;
import com.gadatiaamaan.thermaroute.stream.MonitoringStreams;
import com.gadatiaamaan.thermaroute.world.Scenario;
import com.gadatiaamaan.thermaroute.world.Worlds;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ReferenceController {

    private final Airports airports;
    private final Worlds worlds;
    private final DelayModel delays;
    private final Leadership leadership;
    private final MonitoringStreams streams;
    private final Object evaluation;

    public ReferenceController(Airports airports, Worlds worlds, DelayModel delays, Leadership leadership,
                               MonitoringStreams streams) {
        this.airports = airports;
        this.worlds = worlds;
        this.delays = delays;
        this.leadership = leadership;
        this.streams = streams;
        try (InputStream in = getClass().getResourceAsStream("/data/model-evaluation.json")) {
            this.evaluation = Json.MAPPER.readValue(in, Object.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GetMapping("/airports")
    Collection<Airport> airports() {
        return airports.all();
    }

    @GetMapping("/scenarios")
    List<Scenario> scenarios() {
        return worlds.scenarios();
    }

    @GetMapping("/products")
    List<Product> products() {
        return Products.ALL;
    }

    @GetMapping("/containers")
    List<ContainerType> containers() {
        return Containers.ALL;
    }

    /** How well the delay model did on days it wasn't built from. */
    @GetMapping("/model")
    Map<String, Object> model() {
        return Map.of("flightsMeasured", delays.flightsMeasured(), "evaluation", evaluation);
    }

    @GetMapping("/status")
    Map<String, Object> status() {
        return Map.of("leader", leadership.leading(), "monitoring", streams.state());
    }
}
