package com.gadatiaamaan.thermaroute.run;

import java.time.Instant;

/**
 * One simulated day.
 *
 * @param policy WATCH: ThermaRoute warns and suggests, people decide. ACT: ThermaRoute's duty rules also apply
 *               the recommended fix as soon as a shipment is at risk.
 */
public record Run(long id, String scenario, String policy, double speed, long seed, int shipments, Instant simStart,
                  Instant simEnd, Instant simNow, String status, Instant createdAt, Instant finishedAt) {

    public boolean running() {
        return status.equals("RUNNING");
    }

    public boolean acts() {
        return policy.equals("ACT");
    }
}
