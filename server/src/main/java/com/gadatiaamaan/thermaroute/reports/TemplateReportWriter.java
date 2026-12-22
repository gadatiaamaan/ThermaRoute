package com.gadatiaamaan.thermaroute.reports;

import static com.gadatiaamaan.thermaroute.reports.Times.show;

import com.gadatiaamaan.thermaroute.thermal.Place;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Writes a deviation report in a fixed layout, from the facts alone. Always available, and the report used when
 * no language model is set up or a model's report fails the fact check.
 */
@Component
public class TemplateReportWriter implements ReportWriter {

    @Override
    public String name() {
        return "template";
    }

    @Override
    public String write(Facts f) {
        Map<String, Object> s = f.shipment();
        var out = new StringBuilder();
        out.append("# Temperature deviation report: ").append(s.get("id")).append("\n\n");
        out.append("## Shipment\n\n");
        out.append("- Product: ").append(s.get("product")).append(", labelled for ").append(s.get("labelRange"))
                .append(", ruined at once outside ").append(s.get("hardLimits")).append('\n');
        out.append("- Allowed time out of range: ").append(s.get("budgetMinutes")).append(" minutes in all\n");
        out.append("- Packed in: ").append(s.get("container")).append('\n');
        out.append("- From ").append(s.get("shipper")).append(" at ").append(s.get("from")).append(" to ")
                .append(s.get("consignee")).append(" at ").append(s.get("to")).append('\n');
        out.append("- Handed over ").append(show(s.get("handedOver"))).append(", due ").append(show(s.get("due")))
                .append(s.get("delivered") == null ? ", not yet delivered" : ", delivered " + show(s.get("delivered")))
                .append("\n\n");

        out.append("## Summary\n\n");
        boolean ruined = Boolean.TRUE.equals(s.get("ruined"));
        int count = (int) number(f.summary().get("excursions"));
        double minutes = number(f.summary().get("minutesOutOfRange"));
        if (count == 0) {
            out.append("The product stayed within ").append(s.get("labelRange")).append(" for the whole trip.");
        } else {
            out.append("The product left ").append(s.get("labelRange")).append(' ')
                    .append(count == 1 ? "once" : count == 2 ? "twice" : count + " times")
                    .append(", for %.0f minutes in all".formatted(minutes))
                    .append(" of the ").append(s.get("budgetMinutes")).append(" allowed.");
        }
        out.append(ruined ? " It can no longer be used: " + s.get("ruinedReason")
                : count == 0 ? "" : " It stayed within its limits and can be released, subject to quality review.");
        out.append("\n\n");

        if (!f.flights().isEmpty()) {
            out.append("## Flights\n\n| Flight | From | To | Left | Minutes late leaving | Arrived | Minutes late arriving |\n");
            out.append("|---|---|---|---|---|---|---|\n");
            for (var flight : f.flights()) {
                out.append("| ").append(flight.get("flight")).append(" | ").append(flight.get("from")).append(" | ")
                        .append(flight.get("to")).append(" | ").append(show(flight.get("departed"))).append(" | ")
                        .append(flight.get("minutesLateLeaving")).append(" | ")
                        .append(flight.containsKey("arrived") ? show(flight.get("arrived")) : "not yet").append(" | ")
                        .append(flight.getOrDefault("minutesLateArriving", "")).append(" |\n");
            }
            out.append('\n');
        }
        if (!f.disruptions().isEmpty()) {
            out.append("## Disruptions\n\n");
            for (var d : f.disruptions()) {
                out.append("- ").append(show(d.get("at"))).append(": ").append(d.get("what"));
                if (d.containsKey("flight")) {
                    out.append(", ").append(d.get("flight"));
                }
                if (d.containsKey("by")) {
                    out.append(" by ").append(d.get("by").toString().toLowerCase());
                }
                if (d.get("flights") instanceof List<?> list && !list.isEmpty()) {
                    out.append(" onto ").append(String.join(", ", list.stream().map(Object::toString).toList()));
                }
                out.append(" at ").append(d.get("airport")).append('\n');
            }
            out.append('\n');
        }
        if (count > 0) {
            out.append("## Excursions\n\n| Started | Ended | Minutes | Direction | Peak °C | Where | Outside °C |\n");
            out.append("|---|---|---|---|---|---|---|\n");
            for (var x : f.excursions()) {
                out.append("| ").append(show(x.get("started"))).append(" | ")
                        .append(x.containsKey("ended") ? show(x.get("ended")) : "still out").append(" | ")
                        .append(x.getOrDefault("minutes", "")).append(" | ").append(direction(x.get("direction"))).append(" | ")
                        .append(x.getOrDefault("peakTemperature", x.get("firstTemperature"))).append(" | ")
                        .append(sentence(Place.phrase(x.get("place")))).append(x.get("airport") == null ? "" : " at " + x.get("airport"))
                        .append(" | ").append(x.get("outsideTemperature")).append(" |\n");
            }
            out.append('\n');
        }
        if (!f.actions().isEmpty()) {
            out.append("## What was done\n\n");
            for (var a : f.actions()) {
                out.append("- ").append(show(a.get("at"))).append(": ").append(a.get("action")).append(", chosen by ")
                        .append(a.get("by").equals("THERMAROUTE") ? "ThermaRoute's duty rules" : a.get("by"))
                        .append(". Forecast chance of ruin %.0f%% before, %.0f%% with it.\n".formatted(
                                number(a.get("chanceRuinedBefore")) * 100, number(a.get("chanceRuinedAfter")) * 100));
            }
            out.append('\n');
        }
        if (!f.alerts().isEmpty()) {
            out.append("## Alerts\n\n");
            for (var a : f.alerts()) {
                out.append("- ").append(show(a.get("opened"))).append(", ").append(a.get("severity").toString().toLowerCase())
                        .append(": ").append(a.get("message"));
                if (a.containsKey("acknowledgedBy")) {
                    out.append(" Acknowledged by ").append(a.get("acknowledgedBy")).append(" at ").append(show(a.get("acknowledged")));
                    if (a.containsKey("acknowledgedNote")) {
                        out.append(": \"").append(a.get("acknowledgedNote")).append('"');
                    }
                    out.append('.');
                } else {
                    out.append(" Not acknowledged; last with ").append(lastWith(a.get("lastWith"))).append('.');
                }
                out.append('\n');
            }
            out.append('\n');
        }
        Map<String, Object> audit = f.audit();
        out.append("## Record\n\n");
        out.append("The audit trail has ").append(audit.get("entries")).append(" entries");
        if (Boolean.TRUE.equals(audit.get("intact"))) {
            out.append(" and checks out. Its latest hash is `").append(audit.get("latestHash"))
                    .append("`: if any entry is changed later, the trail will no longer match it.\n");
        } else {
            out.append(", and **does not check out**: ").append(audit.get("problem")).append('\n');
        }
        return out.toString();
    }

    private static String direction(Object direction) {
        return "HIGH".equals(direction) ? "Too warm" : "LOW".equals(direction) ? "Too cold" : String.valueOf(direction);
    }

    private static String sentence(String phrase) {
        return phrase.isEmpty() ? phrase : Character.toUpperCase(phrase.charAt(0)) + phrase.substring(1);
    }

    /** "Station agent at IAH" becomes "the station agent at IAH", and so on. */
    private static String lastWith(Object role) {
        String said = String.valueOf(role);
        return said.startsWith("Quality") ? "quality assurance" : "the " + Character.toLowerCase(said.charAt(0)) + said.substring(1);
    }

    static double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }
}
