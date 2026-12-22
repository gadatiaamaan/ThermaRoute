package com.gadatiaamaan.thermaroute.api;

import java.util.Map;
import java.util.NoSuchElementException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.kafka.KafkaException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class Errors {

    private static final Logger log = LoggerFactory.getLogger(Errors.class);

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> missing(NoSuchElementException e) {
        return error(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    ResponseEntity<Map<String, String>> invalid(Exception e) {
        String message = e instanceof HttpMessageNotReadableException ? "The request body couldn't be read" : e.getMessage();
        return error(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<Map<String, String>> conflict(IllegalStateException e) {
        return error(HttpStatus.CONFLICT, e.getMessage());
    }

    /** Kafka or the database couldn't be reached. Nothing was changed, and the request can be tried again. */
    @ExceptionHandler({KafkaException.class, DataAccessException.class})
    ResponseEntity<Map<String, String>> unavailable(RuntimeException e) {
        log.warn("A request failed because {} couldn't be reached: {}",
                e instanceof KafkaException ? "Kafka" : "the database", e.toString());
        return error(HttpStatus.SERVICE_UNAVAILABLE, (e instanceof KafkaException ? "Kafka" : "The database")
                + " couldn't be reached. Try again in a moment.");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message == null ? status.getReasonPhrase() : message));
    }
}
