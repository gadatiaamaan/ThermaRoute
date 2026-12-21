package com.gadatiaamaan.thermaroute.config;

import com.gadatiaamaan.thermaroute.messages.Json;
import com.gadatiaamaan.thermaroute.messages.Topics;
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
