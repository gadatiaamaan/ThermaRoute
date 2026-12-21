package com.gadatiaamaan.thermaroute.reference;

import java.time.ZoneId;

/**
 * An airport ThermaRoute covers.
 *
 * @param coolRoom whether a cargo handler there has a temperature-controlled room for medicine, so a shipment can
 *                 wait indoors at the right temperature instead of in a general warehouse
 */
public record Airport(String code, String name, String city, double latitude, double longitude, ZoneId timeZone,
                      boolean coolRoom) {
}
