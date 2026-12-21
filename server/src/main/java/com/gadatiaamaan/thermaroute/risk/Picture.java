package com.gadatiaamaan.thermaroute.risk;

import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.simulation.LegStatus;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Everything ThermaRoute knows about a shipment at one moment, from its tracker and from airline messages. This
 * is all a forecast is given: never the simulation's own truth.
 *
 * @param estimate   ThermaRoute's estimate of the container, worked out from the tracker's readings
 * @param estimateAt when that estimate is for
 * @param minutesOut minutes outside the label range so far
 * @param place      where the handlers last scanned it
 * @param airport    the airport it was last at
 */
public record Picture(String shipmentId, Product product, ContainerType container, Instant tenderedAt,
                      String origin, String destination, List<KnownLeg> legs, Set<String> holds,
                      ContainerState estimate, Instant estimateAt, double minutesOut, boolean ruined,
                      boolean delivered, Place place, String airport) {

    /** One flight of the trip as ThermaRoute knows it. */
    public record KnownLeg(String flightId, String origin, String destination, Instant scheduledDeparture,
                           Instant scheduledArrival, LegStatus status, Instant departedAt, Instant arrivedAt) {
    }

    public Picture {
        legs = List.copyOf(legs);
        holds = Set.copyOf(holds);
    }

    public List<KnownLeg> activeLegs() {
        return legs.stream().filter(leg -> leg.status().active()).toList();
    }

    public Picture withLegs(List<KnownLeg> newLegs) {
        return new Picture(shipmentId, product, container, tenderedAt, origin, destination, newLegs, holds, estimate,
                estimateAt, minutesOut, ruined, delivered, place, airport);
    }

    public Picture withHolds(Set<String> newHolds) {
        return new Picture(shipmentId, product, container, tenderedAt, origin, destination, legs, newHolds, estimate,
                estimateAt, minutesOut, ruined, delivered, place, airport);
    }
}
