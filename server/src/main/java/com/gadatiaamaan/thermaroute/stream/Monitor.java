package com.gadatiaamaan.thermaroute.stream;

import com.gadatiaamaan.thermaroute.messages.Reading;
import java.time.Instant;
import java.util.TreeMap;

/**
 * What the stream remembers about one shipment between readings. Kept in a Kafka Streams state store, which is
 * backed by a Kafka topic, so it survives a server being stopped.
 */
public class Monitor {

    /** The sequence number of the next reading to process. */
    public long nextSequence = 1;
    /** Readings that arrived ahead of one still missing, by sequence number. */
    public TreeMap<Long, Reading> waiting = new TreeMap<>();
    /** The last reading processed. */
    public Reading last;

    public boolean open;
    public Instant openedAt;
    public long openedSequence;
    /** HIGH or LOW. */
    public String direction;
    public double peak;

    /** Total minutes outside the label range so far, including the excursion still open. */
    public double minutesOut;
    public int excursions;
    public boolean halfUsed;
    public boolean usedUp;
    public boolean hardCrossed;
    public int repeats;
    public int missing;
}
