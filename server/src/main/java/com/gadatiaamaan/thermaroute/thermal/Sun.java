package com.gadatiaamaan.thermaroute.thermal;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

/**
 * Height of the sun in the sky, from the usual approximations for its position (accurate to about a degree,
 * which is plenty for estimating how hot a box on the apron gets).
 */
public final class Sun {

    private Sun() {
    }

    /** Degrees above the horizon. Negative at night. */
    public static double elevation(double latitude, double longitude, Instant when) {
        ZonedDateTime utc = when.atZone(ZoneOffset.UTC);
        double dayOfYear = utc.getDayOfYear();
        double hour = utc.getHour() + utc.getMinute() / 60.0 + utc.getSecond() / 3600.0;
        double gamma = 2 * Math.PI / 365 * (dayOfYear - 1 + (hour - 12) / 24);

        double declination = 0.006918 - 0.399912 * Math.cos(gamma) + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2 * gamma) + 0.000907 * Math.sin(2 * gamma)
                - 0.002697 * Math.cos(3 * gamma) + 0.00148 * Math.sin(3 * gamma);
        double equationOfTime = 229.18 * (0.000075 + 0.001868 * Math.cos(gamma) - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2 * gamma) - 0.040849 * Math.sin(2 * gamma));

        double solarMinutes = hour * 60 + equationOfTime + 4 * longitude;
        double hourAngle = Math.toRadians(solarMinutes / 4 - 180);
        double lat = Math.toRadians(latitude);
        double cosZenith = Math.sin(lat) * Math.sin(declination)
                + Math.cos(lat) * Math.cos(declination) * Math.cos(hourAngle);
        return 90 - Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cosZenith))));
    }
}
