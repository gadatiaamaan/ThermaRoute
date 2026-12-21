package com.gadatiaamaan.thermaroute.risk;

import java.util.List;
import java.util.Map;

/**
 * Something that could be done about a shipment, with a forecast of how it would go.
 *
 * @param id          stable while the situation lasts: keep, hold, or rebook:&lt;first flight id&gt;
 * @param flights     for a rebooking, the new flights
 * @param holds       for a hold, the airports where the shipment would wait in a cool room
 * @param recommended whether ThermaRoute advises it
 */
public record Option(String id, Kind kind, String title, String explanation, List<Map<String, Object>> flights,
                     List<String> holds, Forecast forecast, boolean recommended) {

    public enum Kind {
        /** Leave the plan as it is. */
        KEEP,
        /** Keep the flights, but wait in cool rooms until just before loading instead of on the apron. */
        HOLD,
        /** Move to other flights. */
        REBOOK
    }

    public Option asRecommended() {
        return new Option(id, kind, title, explanation, flights, holds, forecast, true);
    }
}
