package com.gadatiaamaan.thermaroute.trends;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** What happened in runs that have been played: the numbers that show whether ThermaRoute helped. */
@Repository
public class RunSummaries {

    private final JdbcClient db;

    public RunSummaries(JdbcClient db) {
        this.db = db;
    }

    /** One row per run: how many shipments, how many ruined, how much value lost, and how late. */
    public List<Map<String, Object>> runs() {
        return db.sql("""
                select r.id, r.scenario, r.policy, r.seed, r.status, r.shipments,
                       count(*) filter (where s.status = 'DELIVERED')                         as delivered,
                       count(*) filter (where s.ruined)                                       as ruined,
                       coalesce(sum(s.value_usd) filter (where s.ruined), 0)                  as value_lost_usd,
                       count(*) filter (where s.excursions > 0)                               as with_excursion,
                       coalesce(round(sum(s.minutes_out)::numeric, 0), 0)                     as minutes_out,
                       count(*) filter (where s.delivered_at > s.due_at)                      as delivered_late,
                       (select count(*) from commands c join shipments x on x.id = c.shipment_id
                        where x.run_id = r.id)                                                as fixes_applied,
                       (select count(*) from alerts a where a.run_id = r.id)                  as alerts
                from runs r left join shipments s on s.run_id = r.id
                group by r.id order by r.id desc
                """).query((rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    var meta = rs.getMetaData();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        row.put(camel(meta.getColumnLabel(i)), rs.getObject(i));
                    }
                    return row;
                }).list();
    }

    /** Where excursions started across all runs: airport and place. */
    public List<Map<String, Object>> excursionsByPlace() {
        return rows("""
                select details->>'airport' as airport, details->>'place' as place, count(*) as excursions
                from audit_log where kind = 'EXCURSION_STARTED' and details->>'airport' is not null
                group by 1, 2 order by 3 desc
                """);
    }

    /** Hours of the day, local to the airport, at which excursions started. */
    public List<Map<String, Object>> excursionsByHour() {
        return rows("""
                select extract(hour from happened_at at time zone 'UTC')::int as hour_utc, count(*) as excursions
                from audit_log where kind = 'EXCURSION_STARTED' group by 1 order by 1
                """);
    }

    private List<Map<String, Object>> rows(String sql) {
        return db.sql(sql).query((rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            var meta = rs.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                row.put(camel(meta.getColumnLabel(i)), rs.getObject(i));
            }
            return row;
        }).list();
    }

    static String camel(String column) {
        var out = new StringBuilder();
        boolean upper = false;
        for (char c : column.toCharArray()) {
            if (c == '_') {
                upper = true;
            } else {
                out.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return out.toString();
    }
}
