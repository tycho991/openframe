package io.github.tycho991.openframe.core.api

import java.time.DateTimeException
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The frame's time zone as an ID that browsers accept, for `State.timeZone`:
 * - a zone with a fixed offset (`Z`, `GMT`, `GMT+01:00`, `Etc/GMT-1`, `-05:00`) as `UTC` or as its ISO offset, because
 *   browsers reject `Z` and `GMT+01:00`;
 * - any other zone as its ID (`Europe/Berlin`, `CET`);
 * - a zone the time zone data does not know as `UTC`, the zone in which the frame then places capture times.
 */
fun reportedZoneId(zone: () -> ZoneId): String {
    val id =
        try {
            zone()
        } catch (_: DateTimeException) {
            return UTC
        }
    val fixed = id.normalized() as? ZoneOffset ?: return id.id
    return if (fixed.totalSeconds == 0) UTC else fixed.id
}

private const val UTC = "UTC"
