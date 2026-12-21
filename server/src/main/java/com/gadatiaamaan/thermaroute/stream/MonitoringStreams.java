package com.gadatiaamaan.thermaroute.stream;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StreamsConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Runs the excursion detector. Exactly-once processing means a reading's effect on a shipment's monitor, the
 * events it causes, and the record of having read it are saved together or not at all, so a crash can't count a
 * reading twice or lose an event.
 */
@Component
public class MonitoringStreams implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(MonitoringStreams.class);

    private final KafkaProperties kafka;
    private final String stateDir;
    private KafkaStreams streams;

    public MonitoringStreams(KafkaProperties kafka, @Value("${thermaroute.streams-state:}") String stateDir) {
        this.kafka = kafka;
        this.stateDir = stateDir;
    }

    @Override
    public void start() {
        try {
            var props = new Properties();
            props.put(StreamsConfig.APPLICATION_ID_CONFIG, "thermaroute-monitoring");
            props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()));
            props.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, StreamsConfig.EXACTLY_ONCE_V2);
            props.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, 200);
            props.put(StreamsConfig.STATE_DIR_CONFIG, stateDir.isBlank()
                    ? Files.createTempDirectory("thermaroute-streams").toString() : Path.of(stateDir).toString());
            props.put(StreamsConfig.consumerPrefix("auto.offset.reset"), "earliest");
            streams = new KafkaStreams(MonitoringTopology.build(), props);
            streams.setUncaughtExceptionHandler(e -> {
                log.error("The excursion detector failed, and is being restarted", e);
                return org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse.REPLACE_THREAD;
            });
            streams.start();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Override
    public void stop() {
        if (streams != null) {
            streams.close(Duration.ofSeconds(10));
            streams = null;
        }
    }

    @Override
    public boolean isRunning() {
        return streams != null;
    }

    public String state() {
        return streams == null ? "STOPPED" : streams.state().name();
    }
}
