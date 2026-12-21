package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.reference.Containers;
import com.gadatiaamaan.thermaroute.reference.Products;
import com.gadatiaamaan.thermaroute.trends.RouteRisk;
import com.gadatiaamaan.thermaroute.trends.RunSummaries;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trends")
public class TrendController {

    private final RouteRisk routeRisk;
    private final RunSummaries summaries;

    public TrendController(RouteRisk routeRisk, RunSummaries summaries) {
        this.routeRisk = routeRisk;
        this.summaries = summaries;
    }

    /** Every airport by month, for departures at one local hour. */
    @GetMapping("/departures")
    List<RouteRisk.Cell> byMonth(@RequestParam(defaultValue = "INSULIN") String product,
                                 @RequestParam(defaultValue = "BLANKET") String container,
                                 @RequestParam(defaultValue = "15") int hour) {
        if (hour < 0 || hour > 23) {
            throw new IllegalArgumentException("The hour must be 0 to 23");
        }
        return routeRisk.byMonth(Products.get(product), Containers.get(container), hour);
    }

    /** One airport by month and hour. */
    @GetMapping("/departures/{airport}")
    List<RouteRisk.Cell> byHour(@PathVariable String airport, @RequestParam(defaultValue = "INSULIN") String product,
                                @RequestParam(defaultValue = "BLANKET") String container) {
        return routeRisk.byHour(airport.toUpperCase(), Products.get(product), Containers.get(container));
    }

    @GetMapping("/runs")
    List<Map<String, Object>> runs() {
        return summaries.runs();
    }

    @GetMapping("/excursions")
    Map<String, Object> excursions() {
        return Map.of("byPlace", summaries.excursionsByPlace(), "byHourUtc", summaries.excursionsByHour());
    }
}
