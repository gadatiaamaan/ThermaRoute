package com.gadatiaamaan.thermaroute.reports;

import com.gadatiaamaan.thermaroute.messages.Json;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks that a written report states only what its facts say: every number, time, airport, and flight in it
 * must come from the facts. A report from a language model that fails is not used.
 */
public final class FactCheck {

    /** What the check found. Empty problems means the report passed. */
    public record Result(boolean passed, List<String> problems, int numbersChecked, int namesChecked) {
    }

    private static final Pattern TIME = Pattern.compile("\\b(\\d{1,2}):(\\d{2})\\b");
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])-?\\d+(?:[.,]\\d+)?");
    private static final Pattern AIRPORT = Pattern.compile("\\b[A-Z]{3}\\b");
    private static final Pattern FLIGHT = Pattern.compile("\\b([A-Z0-9]{2}) ?(\\d{1,4})\\b");
    private static final Pattern HASH = Pattern.compile("\\b[0-9a-f]{64}\\b");
    /** Capital-letter words that aren't airports. */
    private static final Set<String> WORDS = Set.of("UTC", "THE", "AND", "NOT", "FOR", "QA", "USD", "GDP", "SOP");

    private FactCheck() {
    }

    public static Result check(String report, Facts facts) {
        String known = Json.text(facts);
        Set<Double> numbers = new HashSet<>();
        Matcher n = NUMBER.matcher(known);
        while (n.find()) {
            double value = Double.parseDouble(n.group().replace(",", ""));
            numbers.add(value);
            numbers.add((double) Math.round(value));
            numbers.add(Math.round(value * 10) / 10.0);
            numbers.add((double) Math.round(value * 100));
            numbers.add(Math.abs(value));
        }
        Set<String> times = new HashSet<>();
        Matcher iso = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z").matcher(known);
        while (iso.find()) {
            var t = Instant.parse(iso.group()).atZone(ZoneOffset.UTC);
            times.add("%02d:%02d".formatted(t.getHour(), t.getMinute()));
            numbers.add((double) t.getDayOfMonth());
            numbers.add((double) t.getYear());
        }
        List<String> problems = new ArrayList<>();
        String text = HASH.matcher(report).replaceAll(m -> known.contains(m.group()) ? "" : "HASH?");
        if (text.contains("HASH?")) {
            problems.add("It quotes an audit hash that isn't the trail's.");
        }

        int numbersChecked = 0;
        Matcher t = TIME.matcher(text);
        while (t.find()) {
            numbersChecked++;
            String time = "%02d:%s".formatted(Integer.parseInt(t.group(1)), t.group(2));
            if (!times.contains(time)) {
                problems.add("The time " + t.group() + " isn't in the facts.");
            }
        }
        text = TIME.matcher(text).replaceAll(" ");

        int names = 0;
        Matcher f = FLIGHT.matcher(text);
        Set<String> flights = new HashSet<>();
        while (f.find()) {
            String label = f.group(1) + " " + f.group(2);
            if (f.group(1).chars().anyMatch(Character::isLetter) && !f.group(1).chars().allMatch(Character::isDigit)) {
                names++;
                flights.add(label);
                if (!known.contains(label)) {
                    problems.add("The flight " + label + " isn't in the facts.");
                }
            }
        }
        for (String flight : flights) {
            text = text.replace(flight, " ").replace(flight.replace(" ", ""), " ");
        }
        Matcher a = AIRPORT.matcher(text);
        while (a.find()) {
            if (WORDS.contains(a.group())) {
                continue;
            }
            names++;
            if (!known.contains('"' + a.group() + '"') && !known.contains(" " + a.group())) {
                problems.add("The airport " + a.group() + " isn't in the facts.");
            }
        }
        Matcher number = NUMBER.matcher(text);
        while (number.find()) {
            numbersChecked++;
            double value = Double.parseDouble(number.group().replace(",", ""));
            boolean found = numbers.contains(value) || numbers.stream().anyMatch(k -> Math.abs(k - value) < 0.051);
            if (!found) {
                problems.add("The number " + number.group() + " isn't in the facts.");
            }
        }
        return new Result(problems.isEmpty(), problems.stream().distinct().toList(), numbersChecked, names);
    }
}
