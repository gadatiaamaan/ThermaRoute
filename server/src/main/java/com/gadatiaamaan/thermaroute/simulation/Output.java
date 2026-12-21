package com.gadatiaamaan.thermaroute.simulation;

import com.gadatiaamaan.thermaroute.messages.Reading;
import com.gadatiaamaan.thermaroute.messages.ShipmentEvent;

/** Where the simulation sends what trackers, airlines, and handlers report. */
public interface Output {

    void reading(Reading reading);

    void event(ShipmentEvent event);
}
