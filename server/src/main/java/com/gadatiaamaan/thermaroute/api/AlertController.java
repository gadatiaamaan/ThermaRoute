package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.alerts.Alert;
import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.run.RunService;
import com.gadatiaamaan.thermaroute.tracking.ShipmentViews;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alerts;
    private final ShipmentViews views;
    private final RunService runs;

    public AlertController(AlertService alerts, ShipmentViews views, RunService runs) {
        this.alerts = alerts;
        this.views = views;
        this.runs = runs;
    }

    public record Acknowledgement(String by, String note) {
    }

    @PostMapping("/{id}/acknowledge")
    Alert acknowledge(@PathVariable long id, @RequestBody Acknowledgement body) {
        if (body == null || body.by() == null || body.by().isBlank()) {
            throw new IllegalArgumentException("Say who is acknowledging the alert");
        }
        if (body.note() != null && body.note().length() > 500) {
            throw new IllegalArgumentException("Keep the note under 500 characters");
        }
        Alert alert = alerts.find(id);
        var shipment = views.basics(alert.shipmentId()).orElseThrow();
        var at = runs.find(alert.runId()).simNow();
        return alerts.acknowledge(id, body.by().strip(), body.note(), at, shipment);
    }
}
