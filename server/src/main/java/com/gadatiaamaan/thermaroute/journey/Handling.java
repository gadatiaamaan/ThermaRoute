package com.gadatiaamaan.thermaroute.journey;

import java.time.Duration;

/**
 * How cargo is handled around each flight. The times are typical of airline cargo operations.
 *
 * Normally the handler takes cargo out to the apron 65 minutes before the scheduled departure, and it waits there
 * for 45 minutes before being loaded. Delays are usually announced a little at a time, so up to two and a half hours
 * of one catches cargo that has already gone out, and it waits loaded in the plane at the gate. Only the part of a
 * delay beyond that is known in time to keep the cargo inside.
 *
 * When ThermaRoute asks for a cool-room hold, the cargo stays inside until 35 minutes before the plane actually
 * leaves, and goes straight out to be loaded.
 */
public final class Handling {

    public static final Duration OUT_BEFORE_DEPARTURE = Duration.ofMinutes(65);
    public static final Duration ON_APRON = Duration.ofMinutes(45);
    public static final Duration DELAY_THAT_CATCHES_CARGO = Duration.ofMinutes(150);
    public static final Duration HOLD_OUT_BEFORE_DEPARTURE = Duration.ofMinutes(35);
    public static final Duration HOLD_ON_APRON = Duration.ofMinutes(15);

    /** Unloading and moving cargo inside after a flight lands. */
    public static final Duration UNLOADING = Duration.ofMinutes(40);
    /** Time inside at the destination before it is handed to the receiver's truck. */
    public static final Duration HANDOVER = Duration.ofMinutes(60);
    /** Shortest time between landing and the next flight that cargo can still make. */
    public static final Duration SHORTEST_CONNECTION = Duration.ofMinutes(60);
    /** Shortest connection used when planning, which leaves room for delays. */
    public static final Duration PLANNED_CONNECTION = Duration.ofMinutes(90);
    /** Cargo must be handed to the airline at least this long before its first flight. */
    public static final Duration ACCEPTANCE_CUTOFF = Duration.ofHours(3);

    private Handling() {
    }
}
