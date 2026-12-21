package com.gadatiaamaan.thermaroute.api;

import com.gadatiaamaan.thermaroute.export.RunExport;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExportController {

    private final RunExport export;

    public ExportController(RunExport export) {
        this.export = export;
    }

    @GetMapping("/api/runs/{id}/export")
    ResponseEntity<Map<String, Object>> export(@PathVariable long id, @RequestParam(defaultValue = "15") int every) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"thermaroute-run-" + id + ".json\"")
                .body(export.export(id, Math.max(5, every)));
    }
}
