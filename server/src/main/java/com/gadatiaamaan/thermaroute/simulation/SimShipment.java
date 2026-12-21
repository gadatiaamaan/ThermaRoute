package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.reference.ContainerType;
import com.gadatiaamaan.thermaroute.reference.Product;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A shipment as the simulation handles it. */
public class SimShipment {

    public String id;
    public long runId;
    public int number;
    public Product product;
    public ContainerType container;
    public String shipper;
    public String consignee;
    public String origin;
    public String destination;
    public long valueUsd;
    /** LIVE, or BUFFERS_IN_FLIGHT. */
    public String tracker;
    public Instant tenderedAt;
    public Instant dueAt;
    public List<Leg> legs = new ArrayList<>();
    public TrueState state;
    public transient boolean changed = true;

    public List<Leg> activeLegs() {
        return legs.stream().filter(leg -> leg.status.active()).toList();
    }

    public boolean buffersInFlight() {
        return "BUFFERS_IN_FLIGHT".equals(tracker);
    }
}
