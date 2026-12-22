package com.gadatiaamaan.thermaroute.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.KafkaException;

class ErrorsTest {

    private final Errors errors = new Errors();

    @Test
    void kafkaOrTheDatabaseBeingDownIsWorthTryingAgain() {
        var kafka = errors.unavailable(new KafkaException("Send failed"));
        assertThat(kafka.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(kafka.getBody()).containsEntry("error", "Kafka couldn't be reached. Try again in a moment.");

        var database = errors.unavailable(new DataAccessResourceFailureException("Connection refused"));
        assertThat(database.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(database.getBody()).containsEntry("error", "The database couldn't be reached. Try again in a moment.");
    }

    @Test
    void otherProblemsKeepTheirOwnAnswers() {
        assertThat(errors.missing(new NoSuchElementException("No shipment R1-999")).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(errors.invalid(new IllegalArgumentException("Speed must be above 0")).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(errors.conflict(new IllegalStateException("The run has ended")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }
}
