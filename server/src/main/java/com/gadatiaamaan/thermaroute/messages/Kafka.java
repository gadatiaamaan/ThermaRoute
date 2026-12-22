package com.gadatiaamaan.thermaroute.messages;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.kafka.KafkaException;

/** Waiting for Kafka to confirm a message, for changes that must not be saved unless Kafka has their record. */
public final class Kafka {

    private static final long WAIT_SECONDS = 15;

    private Kafka() {
    }

    /**
     * Waits until Kafka has the message, or throws.
     *
     * @param what what the message is, for the error: "the change of risk"
     */
    public static void confirm(CompletableFuture<?> sent, String what) {
        try {
            sent.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Interrupted while sending " + what + " to Kafka", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new KafkaException("Kafka didn't take " + what, e);
        }
    }
}
