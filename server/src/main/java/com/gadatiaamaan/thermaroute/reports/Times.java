package com.gadatiaamaan.thermaroute.reports;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How reports show times: in UTC, which every airport and quality team reads the same way. */
final class Times {

    static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    private Times() {
    }

    static String show(Object iso) {
        if (iso == null) {
            return "unknown";
        }
        return FORMAT.format(Instant.parse(iso.toString()));
    }
}
