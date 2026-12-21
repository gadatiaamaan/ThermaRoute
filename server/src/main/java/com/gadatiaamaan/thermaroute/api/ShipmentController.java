package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.audit.AuditEntry;
import com.gadatiaamaan.thermaroute.audit.AuditLog;
import com.gadatiaamaan.thermaroute.audit.Verification;
import com.gadatiaamaan.thermaroute.reports.ReportService;
import com.gadatiaamaan.thermaroute.risk.Actions;
import com.gadatiaamaan.thermaroute.risk.ForecastService;
import com.gadatiaamaan.thermaroute.risk.Option;
import com.gadatiaamaan.thermaroute.risk.Pictures;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunService;
import com.gadatiaamaan.thermaroute.shipment.ShipmentQueries;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/shipments/{id}")
public class ShipmentController {

    private final ShipmentQueries shipments;
    private final AuditLog audit;
    private final AlertService alerts;
    private final ReportService reports;
    private final Pictures pictures;
    private final ForecastService forecasts;
    private final Actions actions;
    private final RunService runs;

    public ShipmentController(ShipmentQueries shipments, AuditLog audit, AlertService alerts, ReportService reports,
                              Pictures pictures, ForecastService forecasts, Actions actions, RunService runs) {
        this.shipments = shipments;
        this.audit = audit;
        this.alerts = alerts;
        this.reports = reports;
        this.pictures = pictures;
        this.forecasts = forecasts;
        this.actions = actions;
        this.runs = runs;
    }

    @GetMapping
    Map<String, Object> one(@PathVariable String id) {
        Map<String, Object> shipment = shipments.one(id);
        shipment.put("alerts", alerts.forShipment(id));
        shipment.put("actions", actions.history(id));
        return shipment;
    }

    /** Readings, by default one every 15 minutes. */
    @GetMapping("/readings")
    List<Map<String, Object>> readings(@PathVariable String id, @RequestParam(defaultValue = "15") int every) {
        return shipments.readings(id, Math.max(5, every));
    }

    @GetMapping("/forecasts")
    List<Map<String, Object>> forecasts(@PathVariable String id) {
        return shipments.forecasts(id);
    }

    /** What could be done now, each forecast the same way, with ThermaRoute's recommendation. */
    @GetMapping("/options")
    List<Option> options(@PathVariable String id) {
        Run run = runOf(id);
        var picture = pictures.of(id, run.simNow()).orElseThrow();
        return forecasts.optionFinder(run).options(picture, run.simNow(), seed(id, run));
    }

    public record Apply(String by) {
    }

    @PostMapping("/options/{optionId}/apply")
    Map<String, Object> apply(@PathVariable String id, @PathVariable String optionId, @RequestBody Apply body) {
        if (body == null || body.by() == null || body.by().isBlank()) {
            throw new IllegalArgumentException("Say who is choosing this option");
        }
        Run run = runOf(id);
        if (!run.status().equals("RUNNING") && !run.status().equals("PAUSED")) {
            throw new IllegalStateException("The run has ended");
        }
        if (actions.waiting(id)) {
            throw new IllegalStateException("A change for this shipment is still being put in place");
        }
        var picture = pictures.of(id, run.simNow()).orElseThrow();
        List<Option> options = forecasts.optionFinder(run).options(picture, run.simNow(), seed(id, run));
        Option chosen = options.stream().filter(o -> o.id().equals(optionId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("That option is no longer available"));
        long command = actions.apply(id, run.id(), chosen, options.getFirst().forecast().chanceRuined(), body.by().strip(),
                run.simNow());
        return Map.of("command", command, "option", chosen.title());
    }

    @GetMapping("/audit")
    List<AuditEntry> audit(@PathVariable String id) {
        return audit.entries(id);
    }

    @GetMapping("/audit/verify")
    Verification verify(@PathVariable String id) {
        return audit.verify(id);
    }

    @PostMapping("/report")
    ReportService.Report writeReport(@PathVariable String id) {
        shipments.one(id);
        return reports.write(id);
    }

    @GetMapping("/report")
    ReportService.Report report(@PathVariable String id) {
        return reports.find(id).orElseThrow(() -> new NoSuchElementException("No report has been written for " + id));
    }

    private Run runOf(String id) {
        Object runId = shipments.one(id).get("runId");
        return runs.find(((Number) runId).longValue());
    }

    private static long seed(String id, Run run) {
        return id.hashCode() * 1_000_003L + run.simNow().getEpochSecond() / 900;
    }
}
