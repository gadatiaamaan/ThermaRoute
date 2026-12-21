package com.gadatiaamaan.thermaroute.config;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.Topics;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration
public class KafkaConfig {

    /** Six partitions each, so up to six servers can share the work. */
    static final int PARTITIONS = 6;

    @Bean
    NewTopic readingsTopic() {
        return TopicBuilder.name(Topics.READINGS).partitions(PARTITIONS).replicas(1).build();
    }

    @Bean
    NewTopic eventsTopic() {
        return TopicBuilder.name(Topics.EVENTS).partitions(PARTITIONS).replicas(1).build();
    }

    /**
     * A batch that fails, say because the database is briefly unavailable, is tried again, waiting longer each time
     * up to 30 seconds, for as long as it takes. Nothing is skipped, since a skipped reading or event would be
     * missing from the record for good. Only a message that can't be read at all is logged and passed over.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        var backOff = new ExponentialBackOff(500, 2);
        backOff.setMaxInterval(30_000);
        var handler = new DefaultErrorHandler(backOff);
        handler.addNotRetryableExceptions(UncheckedIOException.class, JsonProcessingException.class);
        return handler;
    }

    /** Sends any message as JSON. Idempotent, so a retry after a network error can't send it twice. */
    @Bean
    KafkaTemplate<String, Object> kafkaTemplate(KafkaProperties properties) {
        Map<String, Object> config = new HashMap<>(properties.buildProducerProperties(null));
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        Serializer<Object> json = (topic, value) -> value == null ? null : Json.write(value);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(config, new StringSerializer(), json));
    }
}
