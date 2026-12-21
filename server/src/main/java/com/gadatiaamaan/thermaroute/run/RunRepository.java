package com.gadatiaamaan.thermaroute.run;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RunRepository {

    private static final String COLUMNS = """
            id, scenario, policy, speed, seed, shipments, sim_start, sim_end, sim_now, status, created_at, finished_at
            """;

    private final JdbcClient db;

    public RunRepository(JdbcClient db) {
        this.db = db;
    }

    public long create(String scenario, String policy, double speed, long seed, int shipments, Instant start,
                       Instant end) {
        return db.sql("""
                insert into runs (scenario, policy, speed, seed, shipments, sim_start, sim_end, sim_now, status)
                values (?, ?, ?, ?, ?, ?, ?, ?, 'RUNNING') returning id
                """).params(scenario, policy, speed, seed, shipments, utc(start), utc(end), utc(start))
                .query(Long.class).single();
    }

    /** The run being simulated, or paused. */
    public Optional<Run> current() {
        return db.sql("select " + COLUMNS + " from runs where status in ('RUNNING', 'PAUSED') order by id desc limit 1")
                .query(RunRepository::map).optional();
    }

    /** The current run, or else the last one. */
    public Optional<Run> latest() {
        return db.sql("select " + COLUMNS + """
                 from runs order by case when status in ('RUNNING', 'PAUSED') then 0 else 1 end, id desc limit 1
                """).query(RunRepository::map).optional();
    }

    public Optional<Run> find(long id) {
        return db.sql("select " + COLUMNS + " from runs where id = ?").param(id).query(RunRepository::map).optional();
    }

    public List<Run> all() {
        return db.sql("select " + COLUMNS + " from runs order by id desc").query(RunRepository::map).list();
    }

    public void advance(long id, Instant simNow) {
        db.sql("update runs set sim_now = ? where id = ?").params(utc(simNow), id).update();
    }

    public void stopOthers() {
        db.sql("update runs set status = 'STOPPED', finished_at = now() where status in ('RUNNING', 'PAUSED')").update();
    }

    public void setStatus(long id, String status) {
        db.sql("""
                update runs set status = ?, finished_at = case when ? in ('FINISHED', 'STOPPED') then now() end
                where id = ?
                """).params(status, status, id).update();
    }

    public void setSpeed(long id, double speed) {
        db.sql("update runs set speed = ? where id = ?").params(speed, id).update();
    }

    private static Run map(ResultSet rs, int n) throws SQLException {
        return new Run(rs.getLong("id"), rs.getString("scenario"), rs.getString("policy"), rs.getDouble("speed"),
                rs.getLong("seed"), rs.getInt("shipments"), instant(rs, "sim_start"), instant(rs, "sim_end"),
                instant(rs, "sim_now"), rs.getString("status"), instant(rs, "created_at"), instant(rs, "finished_at"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        var ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }

    public static java.time.OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
