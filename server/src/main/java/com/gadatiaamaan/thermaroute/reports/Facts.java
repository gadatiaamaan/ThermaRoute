package com.gadatiaamaan.thermaroute.reports;

import java.util.List;
import java.util.Map;

/**
 * Everything a deviation report may say, taken from the audit trail and the shipment's records. A report must
 * not state anything that isn't here.
 */
public record Facts(Map<String, Object> shipment, Map<String, Object> summary, List<Map<String, Object>> flights, List<Map<String, Object>> excursions,
                    Map<String, Object> stability, List<Map<String, Object>> disruptions,
                    List<Map<String, Object>> alerts, List<Map<String, Object>> actions, Map<String, Object> outcome,
                    Map<String, Object> audit) {
}
