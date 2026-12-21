package com.gadatiaamaan.thermaroute.tracking;

import com.gadatiaamaan.thermaroute.thermal.ContainerState;
import java.time.Instant;

/**
 * ThermaRoute's estimate of what is happening inside a container, which it can't see directly. A tracker reports
 * the temperature, but not how much of the cold packs has melted or how much battery is left.
 */
public record Estimate(Instant at, ContainerState state) {
}
