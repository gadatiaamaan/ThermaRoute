package com.gadatiaamaan.thermaroute.world;

/** A real day that can be replayed, from data/scenarios/index.json. */
public record Scenario(String id, String name, String summary, int flightsThatDay, double cancelledShare,
                       double hourLateShare) {
}
