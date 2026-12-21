package com.gadatiaamaan.thermaroute.delays;

import com.gadatiaamaan.thermaroute.delays.FaaStatus.Kind;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads the FAA's National Airspace System status (nasstatus.faa.gov), which lists ground delay programs, ground
 * stops, delays, and closures at US airports. It is free and needs no key.
 */
public class FaaStatusClient {

    private static final Pattern HOURS = Pattern.compile("(\\d+)\\s*hour");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*min");
    private static final DateTimeFormatter UPDATED = DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy 'GMT'", Locale.US);

    private final RestClient http;

    public FaaStatusClient(String baseUrl, Duration timeout) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(timeout);
        requests.setReadTimeout(timeout);
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
    }

    public FaaStatus.Report fetch() {
        String xml = http.get().uri("/api/airport-status-information").retrieve().body(String.class);
        return parse(xml == null ? "" : xml);
    }

    static FaaStatus.Report parse(String xml) {
        Document doc = read(xml);
        Instant updated = updated(text(doc.getDocumentElement(), "Update_Time"));
        List<FaaStatus> statuses = new ArrayList<>();
        for (Element item : elements(doc, "Ground_Delay")) {
            statuses.add(new FaaStatus(text(item, "ARPT"), Kind.GROUND_DELAY_PROGRAM, text(item, "Reason"),
                    duration(text(item, "Avg")), duration(text(item, "Max")), null));
        }
        for (Element item : elements(doc, "Program")) {
            if (item.getParentNode().getNodeName().equals("Ground_Stop_List")) {
                statuses.add(new FaaStatus(text(item, "ARPT"), Kind.GROUND_STOP, text(item, "Reason"),
                        Duration.ZERO, Duration.ZERO, endTime(text(item, "End_Time"), updated)));
            }
        }
        for (Element item : elements(doc, "Delay")) {
            if (!item.getParentNode().getNodeName().equals("Arrival_Departure_Delay_List")) {
                continue;
            }
            NodeList parts = item.getElementsByTagName("Arrival_Departure");
            for (int i = 0; i < parts.getLength(); i++) {
                Element part = (Element) parts.item(i);
                Duration min = duration(text(part, "Min"));
                Duration max = duration(text(part, "Max"));
                Kind kind = part.getAttribute("Type").equalsIgnoreCase("Arrival") ? Kind.ARRIVAL_DELAYS : Kind.DEPARTURE_DELAYS;
                statuses.add(new FaaStatus(text(item, "ARPT"), kind, text(item, "Reason"),
                        min.plus(max).dividedBy(2), max, null));
            }
        }
        for (Element item : elements(doc, "Airport")) {
            if (!item.getParentNode().getNodeName().equals("Airport_Closure_List")) {
                continue;
            }
            String reason = text(item, "Reason");
            // Most listed closures only shut the airport to some aircraft, such as private planes: "AD AP CLSD TO
            // NON SKED TRANSIENT GA ACFT". Only a closure with no such limit stops airline flights.
            if (!reason.toUpperCase(Locale.ROOT).contains("CLSD TO")) {
                statuses.add(new FaaStatus(text(item, "ARPT"), Kind.CLOSED, reason, Duration.ZERO, Duration.ZERO, null));
            }
        }
        return new FaaStatus.Report(updated, statuses);
    }

    /** Reads lengths the way the FAA writes them, such as "1 hour and 20 minutes" or "45 minutes". */
    static Duration duration(String text) {
        Duration result = Duration.ZERO;
        Matcher hours = HOURS.matcher(text);
        if (hours.find()) {
            result = result.plusHours(Long.parseLong(hours.group(1)));
        }
        Matcher minutes = MINUTES.matcher(text);
        if (minutes.find()) {
            result = result.plusMinutes(Long.parseLong(minutes.group(1)));
        }
        return result;
    }

    private static Instant updated(String text) {
        try {
            return LocalDateTime.parse(text.trim().replaceAll("\\s+", " "), UPDATED).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Ground stop end times are written like "4:45 pm EDT". Taken as the next such time after the update, which
     * is close enough to know roughly how long the stop lasts.
     */
    private static Instant endTime(String text, Instant updated) {
        if (updated == null || text.isBlank()) {
            return null;
        }
        Matcher m = Pattern.compile("(\\d{1,2}):(\\d{2})\\s*([ap]m)\\s*([A-Z]{3})", Pattern.CASE_INSENSITIVE).matcher(text);
        if (!m.find()) {
            return null;
        }
        int hour = Integer.parseInt(m.group(1)) % 12 + (m.group(3).equalsIgnoreCase("pm") ? 12 : 0);
        int offset = switch (m.group(4).toUpperCase(Locale.ROOT)) {
            case "EDT" -> -4;
            case "EST", "CDT" -> -5;
            case "CST", "MDT" -> -6;
            case "MST", "PDT" -> -7;
            case "PST" -> -8;
            default -> 0;
        };
        var date = updated.atOffset(ZoneOffset.ofHours(offset)).toLocalDate();
        Instant end = date.atTime(hour, Integer.parseInt(m.group(2))).toInstant(ZoneOffset.ofHours(offset));
        return end.isBefore(updated) ? end.plus(Duration.ofDays(1)) : end;
    }

    private static Document read(String xml) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            // The FAA's file is trusted, but never let an XML file reach out to other files or addresses.
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalArgumentException("The FAA status couldn't be read", e);
        }
    }

    private static List<Element> elements(Document doc, String tag) {
        NodeList nodes = doc.getElementsByTagName(tag);
        List<Element> result = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            result.add((Element) nodes.item(i));
        }
        return result;
    }

    private static String text(Element parent, String tag) {
        NodeList nodes = parent.getElementsByTagName(tag);
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getParentNode() == parent) {
                return node.getTextContent().trim();
            }
        }
        return "";
    }
}
