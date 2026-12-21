package com.gadatiaamaan.thermaroute.delays;

import static org.assertj.core.api.Assertions.assertThat;

import com.gadatiaamaan.thermaroute.delays.FaaStatus.Kind;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class FaaStatusClientTest {

    @Test
    void readsARealReport() throws IOException {
        // Saved from nasstatus.faa.gov on 21 December 2026: a ground delay program at SFO, and closures that
        // only apply to some aircraft.
        String xml = new String(getClass().getResourceAsStream("/fixtures/nas-status.xml").readAllBytes(), StandardCharsets.UTF_8);
        FaaStatus.Report report = FaaStatusClient.parse(xml);
        assertThat(report.updated()).isEqualTo(Instant.parse("2026-12-21T06:46:41Z"));
        assertThat(report.statuses()).singleElement().satisfies(status -> {
            assertThat(status.airport()).isEqualTo("SFO");
            assertThat(status.kind()).isEqualTo(Kind.GROUND_DELAY_PROGRAM);
            assertThat(status.reason()).isEqualTo("low ceilings");
            assertThat(status.averageDelay()).isEqualTo(Duration.ofMinutes(80));
            assertThat(status.maximumDelay()).isEqualTo(Duration.ofMinutes(157));
        });
    }

    @Test
    void readsGroundStopsDelaysAndFullClosures() {
        // Laid out the way the FAA's feed is.
        String xml = """
                <AIRPORT_STATUS_INFORMATION><Update_Time>Fri Jul 19 12:00:00 2024 GMT</Update_Time>
                <Delay_type><Name>Ground Stop Programs</Name><Ground_Stop_List>
                  <Program><ARPT>ATL</ARPT><Reason>equipment outage</Reason><End_Time>9:45 am EDT</End_Time></Program>
                </Ground_Stop_List></Delay_type>
                <Delay_type><Name>General Arrival/Departure Delay Info</Name><Arrival_Departure_Delay_List>
                  <Delay><ARPT>DFW</ARPT><Reason>thunderstorms</Reason>
                    <Arrival_Departure Type="Departure"><Min>31 minutes</Min><Max>45 minutes</Max><Trend>Increasing</Trend></Arrival_Departure>
                  </Delay>
                </Arrival_Departure_Delay_List></Delay_type>
                <Delay_type><Name>Airport Closures</Name><Airport_Closure_List>
                  <Airport><ARPT>DEN</ARPT><Reason>snow removal</Reason><Start>Jul 19 at 11:00 UTC.</Start><Reopen>Jul 19 at 14:00 UTC.</Reopen></Airport>
                </Airport_Closure_List></Delay_type>
                </AIRPORT_STATUS_INFORMATION>""";
        FaaStatus.Report report = FaaStatusClient.parse(xml);
        assertThat(report.statuses()).extracting(FaaStatus::airport, FaaStatus::kind).containsExactly(
                org.assertj.core.groups.Tuple.tuple("ATL", Kind.GROUND_STOP),
                org.assertj.core.groups.Tuple.tuple("DFW", Kind.DEPARTURE_DELAYS),
                org.assertj.core.groups.Tuple.tuple("DEN", Kind.CLOSED));
        assertThat(report.statuses().get(0).ends()).isEqualTo(Instant.parse("2024-07-19T13:45:00Z"));
        assertThat(report.statuses().get(1).averageDelay()).isEqualTo(Duration.ofMinutes(38));
    }

    @Test
    void readsLengthsTheWayTheFaaWritesThem() {
        assertThat(FaaStatusClient.duration("1 hour and 20 minutes")).isEqualTo(Duration.ofMinutes(80));
        assertThat(FaaStatusClient.duration("2 hours")).isEqualTo(Duration.ofHours(2));
        assertThat(FaaStatusClient.duration("45 minutes")).isEqualTo(Duration.ofMinutes(45));
        assertThat(FaaStatusClient.duration("")).isZero();
    }

    @Test
    void refusesFilesThatReferToOtherFiles() {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>";
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> FaaStatusClient.parse(xml))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
