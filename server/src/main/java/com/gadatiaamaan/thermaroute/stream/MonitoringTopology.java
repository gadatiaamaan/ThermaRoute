package com.gadatiaamaan.thermaroute.stream;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;
import com.gadatiaamaan.thermaroute.messages.Topics;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.state.Stores;

/** Readings in, shipment events out, with each shipment's monitor kept in a state store. */
public final class MonitoringTopology {

    private MonitoringTopology() {
    }

    public static Topology build() {
        Topology topology = new Topology();
        topology.addSource("readings", Serdes.String().deserializer(), Json.serde(Reading.class).deserializer(),
                Topics.READINGS);
        topology.addProcessor("detector", ExcursionDetector::new, "readings");
        topology.addStateStore(Stores.keyValueStoreBuilder(Stores.persistentKeyValueStore(ExcursionDetector.STORE),
                Serdes.String(), Json.serde(Monitor.class)), "detector");
        topology.addSink("events", Topics.EVENTS, Serdes.String().serializer(),
                Json.serde(ShipmentEvent.class).serializer(), "detector");
        return topology;
    }
}
