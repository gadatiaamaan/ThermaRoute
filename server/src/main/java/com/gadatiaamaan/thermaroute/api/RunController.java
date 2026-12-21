package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.alerts.Alert;
import com.gadatiaamaan.thermaroute.alerts.AlertService;
import com.gadatiaamaan.thermaroute.run.Run;
import com.gadatiaamaan.thermaroute.run.RunRepository;
import com.gadatiaamaan.thermaroute.run.RunService;
import com.gadatiaamaan.thermaroute.shipment.ShipmentQueries;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final RunService service;
    private final RunRepository runs;
    private final ShipmentQueries shipments;
    private final AlertService alerts;

    public RunController(RunService service, RunRepository runs, ShipmentQueries shipments, AlertService alerts) {
        this.service = service;
        this.runs = runs;
        this.shipments = shipments;
        this.alerts = alerts;
    }

    @GetMapping
    List<Run> all() {
        return runs.all();
    }

    /** The run being played, or else the last one. */
    @GetMapping("/current")
    Run current() {
        return runs.latest().orElseThrow(() -> new NoSuchElementException("No run has been started yet"));
    }

    @GetMapping("/{id}")
    Run one(@PathVariable long id) {
        return service.find(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Run start(@RequestBody(required = false) RunService.NewRun request) {
        return service.start(request == null ? new RunService.NewRun(null, null, null, null, null) : request);
    }

    @PostMapping("/{id}/pause")
    Run pause(@PathVariable long id) {
        return service.pause(id);
    }

    @PostMapping("/{id}/resume")
    Run resume(@PathVariable long id) {
        return service.resume(id);
    }

    @PostMapping("/{id}/stop")
    Run stop(@PathVariable long id) {
        return service.stop(id);
    }

    @PutMapping("/{id}/speed")
    Run speed(@PathVariable long id, @RequestBody Map<String, Double> body) {
        Double speed = body.get("speed");
        if (speed == null) {
            throw new IllegalArgumentException("Give a speed");
        }
        return service.speed(id, speed);
    }

    @GetMapping("/{id}/shipments")
    List<Map<String, Object>> shipments(@PathVariable long id) {
        service.find(id);
        return shipments.forRun(id);
    }

    @GetMapping("/{id}/alerts")
    List<Alert> alerts(@PathVariable long id, @RequestParam(defaultValue = "false") boolean open) {
        service.find(id);
        return alerts.forRun(id, open);
    }
}
