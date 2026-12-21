package com.gadatiaamaan.thermaroute.stream;

import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.reference.Product;
import com.gadatiaamaan.thermaroute.reference.Products;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueStore;

/**
 * Watches each shipment's readings and reports when it leaves its temperature range, comes back, uses up its
 * stability budget, or crosses a hard limit.
 *
 * Readings are processed strictly in the tracker's sequence order. A repeat of a reading already processed is
 * dropped. A reading that arrives ahead of an earlier one waits for it, and if the gap isn't filled within
 * {@link #GAP_GIVE_UP} later readings, the missing ones are reported and skipped. So readings that arrive twice or
 * out of order give exactly the same result as readings that arrive perfectly.
 *
 * Time between an out-of-range reading and the next one counts as out of range, which is the cautious choice.
 */
public class ExcursionDetector implements Processor<String, Reading, String, ShipmentEvent> {

    public static final String STORE = "monitors";

    /** How many later readings to wait for a missing one before giving up on it. */
    static final int GAP_GIVE_UP = 6;

    private ProcessorContext<String, ShipmentEvent> context;
    private KeyValueStore<String, Monitor> store;

    @Override
    public void init(ProcessorContext<String, ShipmentEvent> context) {
        this.context = context;
        this.store = context.getStateStore(STORE);
    }

    @Override
    public void process(Record<String, Reading> record) {
        Reading reading = record.value();
        if (reading == null) {
            return;
        }
        String id = reading.shipmentId();
        Monitor monitor = store.get(id);
        if (monitor == null) {
            monitor = new Monitor();
        }
        if (reading.sequence() < monitor.nextSequence || monitor.waiting.containsKey(reading.sequence())) {
            monitor.repeats++;
            store.put(id, monitor);
            return;
        }
        monitor.waiting.put(reading.sequence(), reading);
        boolean finished = drain(monitor, record.timestamp());
        if (finished) {
            store.delete(id);
        } else {
            store.put(id, monitor);
        }
    }

    /** Processes waiting readings in order. Returns true once the final reading has been processed. */
    private boolean drain(Monitor monitor, long timestamp) {
        while (!monitor.waiting.isEmpty()) {
            long first = monitor.waiting.firstKey();
            if (first != monitor.nextSequence) {
                if (monitor.waiting.size() <= GAP_GIVE_UP) {
                    return false;
                }
                Reading after = monitor.waiting.get(first);
                emit(after, EventKind.READINGS_MISSING, "missing-" + monitor.nextSequence, timestamp, details(
                        "fromSequence", monitor.nextSequence, "toSequence", first - 1,
                        "count", first - monitor.nextSequence));
                monitor.missing += (int) (first - monitor.nextSequence);
                monitor.nextSequence = first;
            }
            Reading reading = monitor.waiting.pollFirstEntry().getValue();
            monitor.nextSequence = reading.sequence() + 1;
            if (handle(monitor, reading, timestamp)) {
                return true;
            }
        }
        return false;
    }

    private boolean handle(Monitor monitor, Reading reading, long timestamp) {
        Product product = Products.get(reading.product());
        Reading previous = monitor.last;
        if (previous != null && !product.inRange(previous.temperature())) {
            monitor.minutesOut += Duration.between(previous.at(), reading.at()).toSeconds() / 60.0;
        }
        double temperature = reading.temperature();
        String seq = Long.toString(reading.sequence());

        if (!product.inRange(temperature) && !monitor.open) {
            monitor.open = true;
            monitor.openedAt = reading.at();
            monitor.openedSequence = reading.sequence();
            monitor.direction = temperature > product.high() ? "HIGH" : "LOW";
            monitor.peak = temperature;
            monitor.excursions++;
            emit(reading, EventKind.EXCURSION_STARTED, seq, timestamp, details(
                    "temperature", temperature, "direction", monitor.direction, "range", product.range(),
                    "place", reading.place(), "airport", reading.airport(), "outside", reading.outside()));
        } else if (monitor.open && !product.inRange(temperature)) {
            monitor.peak = "HIGH".equals(monitor.direction) ? Math.max(monitor.peak, temperature)
                    : Math.min(monitor.peak, temperature);
        } else if (monitor.open) {
            closeExcursion(monitor, reading, timestamp, false);
        }

        double budget = product.stability().toMinutes();
        if (!monitor.halfUsed && monitor.minutesOut >= budget / 2) {
            monitor.halfUsed = true;
            emit(reading, EventKind.STABILITY_HALF_USED, seq, timestamp, details(
                    "minutesOut", round(monitor.minutesOut), "budgetMinutes", budget));
        }
        if (!monitor.usedUp && monitor.minutesOut >= budget) {
            monitor.usedUp = true;
            emit(reading, EventKind.STABILITY_USED_UP, seq, timestamp, details(
                    "minutesOut", round(monitor.minutesOut), "budgetMinutes", budget));
        }
        if (!monitor.hardCrossed && product.beyondHardLimits(temperature)) {
            monitor.hardCrossed = true;
            emit(reading, EventKind.HARD_LIMIT_CROSSED, seq, timestamp, details(
                    "temperature", temperature, "limit", temperature < product.hardLow() ? product.hardLow() : product.hardHigh(),
                    "place", reading.place(), "airport", reading.airport()));
        }
        monitor.last = reading;

        if (reading.last()) {
            if (monitor.open) {
                closeExcursion(monitor, reading, timestamp, true);
            }
            emit(reading, EventKind.MONITORING_ENDED, seq, timestamp, details(
                    "readings", reading.sequence(), "excursions", monitor.excursions,
                    "minutesOut", round(monitor.minutesOut), "budgetMinutes", budget,
                    "ruined", monitor.usedUp || monitor.hardCrossed, "repeatsDropped", monitor.repeats,
                    "missing", monitor.missing));
            return true;
        }
        return false;
    }

    private void closeExcursion(Monitor monitor, Reading reading, long timestamp, boolean stillOut) {
        monitor.open = false;
        emit(reading, EventKind.EXCURSION_ENDED, "excursion-" + monitor.openedSequence, timestamp, details(
                "startedAt", monitor.openedAt.toString(),
                "minutes", round(Duration.between(monitor.openedAt, reading.at()).toSeconds() / 60.0),
                "peak", monitor.peak, "direction", monitor.direction, "stillOutAtHandover", stillOut,
                "minutesOutSoFar", round(monitor.minutesOut)));
    }

    private void emit(Reading reading, EventKind kind, String unique, long timestamp, Map<String, Object> details) {
        ShipmentEvent event = ShipmentEvent.of(reading.shipmentId(), reading.runId(), kind, reading.at(), unique, details);
        context.forward(new Record<>(reading.shipmentId(), event, timestamp));
    }

    private static Map<String, Object> details(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                map.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return map;
    }

    private static double round(double minutes) {
        return Math.round(minutes * 10) / 10.0;
    }
}
