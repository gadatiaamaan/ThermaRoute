package com.gadatiaamaan.thermaroute.reference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** The airports in data/airports.json, which data/build.py makes from OurAirports. */
public final class Airports {

    private static final double EARTH_RADIUS_KM = 6371.0;

    private final Map<String, Airport> byCode;

    public Airports(List<Airport> airports) {
        var map = new LinkedHashMap<String, Airport>();
        airports.forEach(airport -> map.put(airport.code(), airport));
        this.byCode = Collections.unmodifiableMap(map);
    }

    public static Airports load() {
        try (InputStream in = Airports.class.getResourceAsStream("/data/airports.json")) {
            List<Airport> airports = new ArrayList<>();
            for (JsonNode node : new ObjectMapper().readTree(in)) {
                airports.add(new Airport(node.get("code").asText(), node.get("name").asText(),
                        node.get("city").asText(), node.get("latitude").asDouble(), node.get("longitude").asDouble(),
                        ZoneId.of(node.get("timeZone").asText()), node.get("coolRoom").asBoolean()));
            }
            return new Airports(airports);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Airport get(String code) {
        Airport airport = byCode.get(code);
        if (airport == null) {
            throw new NoSuchElementException("ThermaRoute doesn't cover the airport " + code);
        }
        return airport;
    }

    public boolean covers(String code) {
        return byCode.containsKey(code);
    }

    public Collection<Airport> all() {
        return byCode.values();
    }

    /** Distance along the surface of the Earth. */
    public static double kilometers(Airport from, Airport to) {
        double lat1 = Math.toRadians(from.latitude());
        double lat2 = Math.toRadians(to.latitude());
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(to.longitude() - from.longitude());
        double a = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }

    /**
     * The point a share of the way along the shortest path between two airports, as {latitude, longitude}.
     * Planes don't fly exactly this path, but it is close enough to draw one on a map.
     */
    public static double[] along(Airport from, Airport to, double share) {
        double lat1 = Math.toRadians(from.latitude());
        double lon1 = Math.toRadians(from.longitude());
        double lat2 = Math.toRadians(to.latitude());
        double lon2 = Math.toRadians(to.longitude());
        double angle = kilometers(from, to) / EARTH_RADIUS_KM;
        if (angle < 1e-9) {
            return new double[] {from.latitude(), from.longitude()};
        }
        double a = Math.sin((1 - share) * angle) / Math.sin(angle);
        double b = Math.sin(share * angle) / Math.sin(angle);
        double x = a * Math.cos(lat1) * Math.cos(lon1) + b * Math.cos(lat2) * Math.cos(lon2);
        double y = a * Math.cos(lat1) * Math.sin(lon1) + b * Math.cos(lat2) * Math.sin(lon2);
        double z = a * Math.sin(lat1) + b * Math.sin(lat2);
        return new double[] {Math.toDegrees(Math.atan2(z, Math.sqrt(x * x + y * y))), Math.toDegrees(Math.atan2(y, x))};
    }
}
