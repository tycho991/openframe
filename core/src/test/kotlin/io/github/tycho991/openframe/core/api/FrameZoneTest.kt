package io.github.tycho991.openframe.core.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.zone.ZoneRulesException

class FrameZoneTest {
    @ParameterizedTest(name = "{0} is reported as {1}")
    @CsvSource(
        "Europe/Berlin, Europe/Berlin",
        "CET, CET",
        "US/Pacific, US/Pacific",
        "Z, UTC",
        "UTC, UTC",
        "GMT, UTC",
        "GMT+00:00, UTC",
        "GMT+01:00, +01:00",
        "Etc/GMT-1, +01:00",
        "-05:00, -05:00",
        "GMT+05:30, +05:30",
    )
    fun `Zone is reported as an ID that browsers accept`(
        zone: String,
        reported: String,
    ) {
        assertEquals(reported, reportedZoneId { ZoneId.of(zone) })
    }

    @Test
    fun `The UTC offset itself is reported as UTC`() {
        assertEquals("UTC", reportedZoneId { ZoneOffset.UTC })
    }

    @Test
    fun `A zone the frame cannot read is reported as UTC`() {
        assertEquals("UTC", reportedZoneId { throw ZoneRulesException("Unknown time-zone ID: Mars/Olympus") })
    }
}
