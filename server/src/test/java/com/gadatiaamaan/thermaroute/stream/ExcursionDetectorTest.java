package com.gadatiaamaan.thermaroute.stream;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.messages.EventKind;
import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExcursionDetectorTest {

    private static final Instant START = Instant.parse("2024-07-19T15:00:00Z");

    private TopologyTestDriver driver;
    private TestInputTopic<String, Reading> readings;
    private TestOutputTopic<String, ShipmentEvent> events;

    @BeforeEach
    void start() {
        var props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "unused:9092");
        driver = new TopologyTestDriver(MonitoringTopology.build(), props);
        readings = driver.createInputTopic(Topics.READINGS, Serdes.String().serializer(), Json.serde(Reading.class).serializer());
        events = driver.createOutputTopic(Topics.EVENTS, Serdes.String().deserializer(), Json.serde(ShipmentEvent.class).deserializer());
    }

    @AfterEach
    void stop() {
        driver.close();
    }

    /** One reading every five minutes, numbered from 1. */
    private static Reading reading(String product, long sequence, double temperature, boolean last) {
        return new Reading("R1-001", 1, product, "BOX_48", sequence, START.plus(Duration.ofMinutes(5 * (sequence - 1))),
                temperature, 30, "RAMP", "DFW", 32.9, -97.0, last);
    }

    private static List<Reading> series(String product, double... temperatures) {
        List<Reading> list = new ArrayList<>();
        for (int i = 0; i < temperatures.length; i++) {
            list.add(reading(product, i + 1, temperatures[i], i == temperatures.length - 1));
        }
        return list;
    }

    private void send(List<Reading> list) {
        list.forEach(r -> readings.pipeInput(r.shipmentId(), r));
    }

    private List<ShipmentEvent> all() {
        return events.readValuesToList();
    }

    @Test
    void reportsAnExcursionAndHowLongItLasted() {
        send(series("VACCINE", 5, 6, 8.4, 9.1, 7.5, 6));
        List<ShipmentEvent> out = all();
        assertThat(out).extracting(ShipmentEvent::kind).containsExactly(
                EventKind.EXCURSION_STARTED, EventKind.EXCURSION_ENDED, EventKind.MONITORING_ENDED);
        assertThat(out.get(0).details()).containsEntry("direction", "HIGH").containsEntry("temperature", 8.4);
        // Out from the 3rd reading to the 5th: 10 minutes.
        assertThat(out.get(1).details()).containsEntry("minutes", 10.0).containsEntry("peak", 9.1);
        assertThat(out.get(2).details()).containsEntry("excursions", 1).containsEntry("minutesOut", 10.0)
                .containsEntry("ruined", false);
    }

    @Test
    void warnsAtHalfTheStabilityBudgetAndWhenItIsUsedUp() {
        // Influenza vaccine may spend 4 hours out of range in all. 49 readings at 9 °C cover 240 minutes.
        double[] temps = new double[52];
        java.util.Arrays.fill(temps, 9);
        temps[0] = 5;
        temps[51] = 5;
        send(series("VACCINE", temps));
        List<ShipmentEvent> out = all();
        assertThat(out).extracting(ShipmentEvent::kind).containsExactly(
                EventKind.EXCURSION_STARTED, EventKind.STABILITY_HALF_USED, EventKind.STABILITY_USED_UP,
                EventKind.EXCURSION_ENDED, EventKind.MONITORING_ENDED);
        assertThat(out.get(2).details()).containsEntry("minutesOut", 240.0);
        assertThat(out.get(4).details()).containsEntry("ruined", true);
    }

    @Test
    void freezingIsAHardLimit() {
        send(series("INSULIN", 5, 3, 1.5, -0.4, 4));
        assertThat(all()).extracting(ShipmentEvent::kind).containsExactly(
                EventKind.EXCURSION_STARTED, EventKind.HARD_LIMIT_CROSSED, EventKind.EXCURSION_ENDED,
                EventKind.MONITORING_ENDED);
    }

    @Test
    void anExcursionStillOpenAtHandoverIsClosedThere() {
        send(series("TABLETS", 20, 26, 27));
        List<ShipmentEvent> out = all();
        assertThat(out.get(1).kind()).isEqualTo(EventKind.EXCURSION_ENDED);
        assertThat(out.get(1).details()).containsEntry("stillOutAtHandover", true);
    }

    @Test
    void repeatedAndShuffledReadingsGiveTheSameResult() {
        List<Reading> clean = series("VACCINE", 5, 6, 8.4, 9.1, 7.5, 6, 9, 9, 5, 5);
        send(clean);
        List<ShipmentEvent> expected = all();

        driver.close();
        start();
        // Each group of three arrives in a jumbled order, the middle group twice, and one reading arrives again at the end.
        List<Reading> messy = new ArrayList<>();
        var random = new java.util.Random(3);
        for (int i = 0; i < clean.size() - 1; i += 3) {
            List<Reading> group = new ArrayList<>(clean.subList(i, Math.min(i + 3, clean.size() - 1)));
            Collections.shuffle(group, random);
            messy.addAll(group);
            if (i == 3) {
                messy.addAll(group);
            }
        }
        messy.add(clean.getLast());
        messy.add(clean.get(4));
        send(messy);
        List<ShipmentEvent> actual = all();

        assertThat(actual).extracting(ShipmentEvent::kind).isEqualTo(expected.stream().map(ShipmentEvent::kind).toList());
        // The same events get the same ids, so if both copies reached the audit trail it would keep only one.
        assertThat(actual).extracting(ShipmentEvent::id).isEqualTo(expected.stream().map(ShipmentEvent::id).toList());
    }

    @Test
    void givesUpOnReadingsThatNeverArrive() {
        List<Reading> list = series("VACCINE", 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5);
        list.remove(2);
        list.remove(2);
        send(list);
        List<ShipmentEvent> out = all();
        assertThat(out.get(0).kind()).isEqualTo(EventKind.READINGS_MISSING);
        assertThat(out.get(0).details()).containsEntry("fromSequence", 3).containsEntry("toSequence", 4)
                .containsEntry("count", 2);
        assertThat(out.getLast().details()).containsEntry("missing", 2);
    }

    @Test
    void keepsShipmentsApart() {
        Reading other = new Reading("R1-002", 1, "VACCINE", "BOX_48", 1, START, 12, 30, "RAMP", "DFW", 0, 0, false);
        readings.pipeInput(other.shipmentId(), other);
        send(series("VACCINE", 5, 5));
        List<ShipmentEvent> out = all();
        assertThat(out).filteredOn(e -> e.shipmentId().equals("R1-002")).extracting(ShipmentEvent::kind)
                .containsExactly(EventKind.EXCURSION_STARTED);
        assertThat(out).filteredOn(e -> e.shipmentId().equals("R1-001")).extracting(ShipmentEvent::kind)
                .containsExactly(EventKind.MONITORING_ENDED);
    }
}
