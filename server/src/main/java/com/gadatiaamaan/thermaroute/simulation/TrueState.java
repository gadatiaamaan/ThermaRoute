package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import com.gadatiaamaan.thermaroute.thermal.Place;
import com.gadatiaamaan.thermaroute.thermal.Unit;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The simulation's own truth about a shipment, which ThermaRoute never sees: the real state of the container, and
 * readings the tracker is holding on to. Stored in the shipments table's world column.
 */
public class TrueState {

    public Unit unit;
    public ContainerState container;
    /** The simulation has worked out everything up to this moment. */
    public Instant steppedTo;
    public long sequence;
    public Instant nextReading;
    public Place place;
    public String airport;
    public String flightId;
    public double latitude;
    public double longitude;
    /** Readings a tracker that goes quiet in flight is keeping until it lands. */
    public List<Reading> buffer = new ArrayList<>();
    /** A reading the network delayed, which goes out after the next one. */
    public Reading delayed;
    /** Airports where a cool-room hold was asked for. */
    public Set<String> holds = new LinkedHashSet<>();
    public boolean delivered;
    /** No flights could be found after a cancellation. */
    public boolean stranded;
}
