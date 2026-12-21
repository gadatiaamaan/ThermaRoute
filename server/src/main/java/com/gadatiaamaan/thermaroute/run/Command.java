package com.gadatiaamaan.thermaroute.run;

import java.util.Map;

/** A change asked for through the API, waiting for the simulation to apply it. */
public record Command(long id, String shipmentId, String kind, Map<String, Object> body) {
}
