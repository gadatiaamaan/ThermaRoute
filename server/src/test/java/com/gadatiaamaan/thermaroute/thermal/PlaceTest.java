package com.gadatiaamaan.thermaroute.thermal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PlaceTest {

    @Test
    void placesReadAsPartOfASentence() {
        assertThat(Place.phrase("RAMP", "ORD")).isEqualTo("on the ramp at ORD");
        assertThat(Place.phrase("COOL_ROOM", "DFW")).isEqualTo("in a cool room at DFW");
        assertThat(Place.phrase("IN_FLIGHT", "RDU")).isEqualTo("on the flight from RDU");
        assertThat(Place.phrase("WAREHOUSE", null)).isEqualTo("in a warehouse");
        assertThat(Place.phrase(null, null)).isEqualTo("somewhere unknown");
        assertThat(Place.phrase("NOWHERE")).isEqualTo("somewhere unknown");
    }
}
