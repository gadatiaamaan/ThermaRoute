package com.gadatiaamaan.thermaroute.run;

import jakarta.annotation.PreDestroy;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Picks one server to run the simulation, forecasts, and alert escalations, which must only happen once.
 *
 * The leader holds a PostgreSQL advisory lock on a connection it keeps open. If that server stops, its connection
 * closes, PostgreSQL releases the lock, and another server takes it within a couple of seconds.
 */
@Component
public class Leadership {

    private static final Logger log = LoggerFactory.getLogger(Leadership.class);
    /** Any number works, as long as every server uses the same one. */
    private static final long LOCK = 0x7468_6572_6d61L;

    private final DataSource dataSource;
    private volatile Connection held;

    public Leadership(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean leading() {
        return held != null;
    }

    @Scheduled(fixedDelay = 2000, initialDelay = 500)
    public synchronized void check() {
        try {
            if (held != null) {
                if (!held.isValid(2)) {
                    log.warn("Lost the connection holding the leader lock");
                    release();
                }
                return;
            }
            Connection connection = dataSource.getConnection();
            boolean got;
            try (var statement = connection.prepareStatement("select pg_try_advisory_lock(?)")) {
                statement.setLong(1, LOCK);
                try (var rs = statement.executeQuery()) {
                    rs.next();
                    got = rs.getBoolean(1);
                }
            }
            if (got) {
                held = connection;
                log.info("This server now runs the simulation, forecasts, and escalations");
            } else {
                connection.close();
            }
        } catch (SQLException e) {
            log.warn("Couldn't check for the leader lock: {}", e.toString());
            release();
        }
    }

    @PreDestroy
    public synchronized void release() {
        if (held != null) {
            try {
                held.close();
            } catch (SQLException ignored) {
                // Closing the connection releases the lock either way.
            }
            held = null;
        }
    }
}
