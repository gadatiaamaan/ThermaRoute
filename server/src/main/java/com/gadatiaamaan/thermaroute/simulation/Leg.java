package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.flights.Flight;
import java.time.Instant;

/** One flight in a shipment's trip. */
public class Leg {

    public int position;
    public String flightId;
    public String carrier;
    public String number;
    public String origin;
    public String destination;
    public Instant scheduledDeparture;
    public Instant scheduledArrival;
    public Instant departedAt;
    public Instant arrivedAt;
    public LegStatus status = LegStatus.PLANNED;
    /** PLAN, AIRLINE, or THERMAROUTE. */
    public String addedBy;
    /** Whether it changed since it was last saved. */
    public transient boolean changed = true;

    public static Leg of(int position, Flight flight, String addedBy) {
        Leg leg = new Leg();
        leg.position = position;
        leg.flightId = flight.id();
        leg.carrier = flight.carrier();
        leg.number = flight.number();
        leg.origin = flight.origin();
        leg.destination = flight.destination();
        leg.scheduledDeparture = flight.scheduledDeparture();
        leg.scheduledArrival = flight.scheduledArrival();
        leg.addedBy = addedBy;
        return leg;
    }

    public String label() {
        return carrier + " " + number;
    }
}
