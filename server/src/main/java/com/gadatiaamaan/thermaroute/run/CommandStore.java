package com.gadatiaamaan.thermaroute.run;

import com.fasterxml.jackson.core.type.TypeReference;
import com.gadatiaamaan.thermaroute.messages.Json;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CommandStore {

    private final JdbcClient db;

    public CommandStore(JdbcClient db) {
        this.db = db;
    }

    public long add(String shipmentId, String kind, Map<String, Object> body) {
        return db.sql("insert into commands (shipment_id, kind, body) values (?, ?, cast(? as jsonb)) returning id")
                .params(shipmentId, kind, Json.text(body)).query(Long.class).single();
    }

    public List<Command> pending(long runId) {
        return db.sql("""
                select c.id, c.shipment_id, c.kind, c.body::text from commands c join shipments s on s.id = c.shipment_id
                where s.run_id = ? and c.applied_at is null order by c.id
                """).param(runId).query((rs, n) -> new Command(rs.getLong(1), rs.getString(2), rs.getString(3),
                        body(rs.getString(4)))).list();
    }

    public void applied(long id, String result) {
        db.sql("update commands set applied_at = now(), result = ? where id = ?").params(result, id).update();
    }

    private static Map<String, Object> body(String json) {
        try {
            return Json.MAPPER.readValue(json, new TypeReference<>() {
            });
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
