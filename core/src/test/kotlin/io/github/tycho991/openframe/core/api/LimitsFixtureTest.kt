package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.auth.PairingManager
import io.github.tycho991.openframe.core.library.Comments
import io.github.tycho991.openframe.core.library.PhotoLibrary
import io.github.tycho991.openframe.core.places.PlaceIndex
import io.github.tycho991.openframe.core.platform.MediaEngine
import io.github.tycho991.openframe.core.settings.BrightnessSettings
import io.github.tycho991.openframe.core.settings.DisplayDay
import io.github.tycho991.openframe.core.settings.DisplayScheduleSettings
import io.github.tycho991.openframe.core.settings.FramePlace
import io.github.tycho991.openframe.core.settings.Settings
import io.github.tycho991.openframe.core.sources.StoredSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File

/**
 * `api/fixtures/limits.json` is the web UI's copy of the frame's limits (spec web-admin, "Limits shared with the
 * frame"; design decision 15 of `webadmin-robustness`). Each value must equal the Kotlin constant and, where the
 * contract states the limit, the contract's `minimum`, `maximum`, `minLength` or `maxLength`.
 */
class LimitsFixtureTest {
    private val fixture: JsonNode =
        JsonMapper().readTree(File(System.getProperty("openframe.limits") ?: error("System property openframe.limits is missing")))
    private val contract: JsonNode =
        YAMLMapper().readTree(File(System.getProperty("openframe.openapi") ?: error("System property openframe.openapi is missing")))

    private fun schema(name: String) = contract.path("components").path("schemas").path(name)

    private fun property(
        schemaName: String,
        vararg path: String,
    ): JsonNode = path.fold(schema(schemaName)) { node, key -> node.path("properties").path(key) }

    /** The schema of the query parameter [name] of `GET` [path]. */
    private fun queryParameter(
        path: String,
        name: String,
    ): JsonNode =
        contract
            .path("paths")
            .path(path)
            .path("get")
            .path("parameters")
            .first { it.path("in").asString() == "query" && it.path("name").asString() == name }
            .path("schema")

    /** A limit: its Kotlin value, and the contract nodes that must state the same. */
    private class Limit(
        val min: Int? = null,
        val max: Int? = null,
        val minLength: Int? = null,
        val maxLength: Int? = null,
        val length: Int? = null,
        val contract: List<JsonNode> = emptyList(),
    )

    private fun range(
        range: IntRange,
        vararg contract: JsonNode,
    ) = Limit(min = range.first, max = range.last, contract = contract.toList())

    private val limits: Map<String, Limit> by lazy {
        mapOf(
            "settings.name" to Limit(maxLength = Settings.NAME_MAX_LENGTH, contract = listOf(property("Settings", "name"))),
            "settings.intervalSeconds" to range(Settings.INTERVAL_SECONDS, property("Settings", "intervalSeconds")),
            "settings.transitionDurationMs" to range(Settings.TRANSITION_DURATION_MS, property("Settings", "transitionDurationMs")),
            "settings.clock.sizePercent" to range(Settings.CLOCK_SIZE_PERCENT, property("Clock", "sizePercent")),
            "settings.cacheBudgetMb" to range(Settings.CACHE_BUDGET_MB, property("Settings", "cacheBudgetMb")),
            "settings.displaySchedule.wakeMinutes" to
                range(DisplayScheduleSettings.WAKE_MINUTES, property("DisplaySchedule", "wakeMinutes")),
            "settings.displaySchedule.dimLevel" to range(DisplayScheduleSettings.DIM_LEVEL, property("DisplaySchedule", "dimLevel")),
            // Stated in the contract as `maxItems`, checked below.
            "settings.displaySchedule.week.windows" to Limit(max = DisplayDay.MAX_WINDOWS),
            "settings.displaySchedule.place.name" to
                Limit(minLength = 1, maxLength = FramePlace.NAME_MAX_LENGTH, contract = listOf(property("FramePlace", "name"))),
            "settings.displaySchedule.place.region" to
                Limit(maxLength = FramePlace.NAME_MAX_LENGTH, contract = listOf(property("FramePlace", "region"))),
            "settings.displaySchedule.place.country" to
                Limit(maxLength = FramePlace.NAME_MAX_LENGTH, contract = listOf(property("FramePlace", "country"))),
            "settings.displaySchedule.place.latitude" to range(FramePlace.LATITUDE, property("FramePlace", "latitude")),
            "settings.displaySchedule.place.longitude" to range(FramePlace.LONGITUDE, property("FramePlace", "longitude")),
            "settings.brightness.level" to range(BrightnessSettings.LEVEL, property("Brightness", "level")),
            "source.name" to Limit(maxLength = StoredSource.NAME_MAX_LENGTH, contract = listOf(property("SourceSettings", "name"))),
            "source.folder" to Limit(maxLength = StoredSource.FOLDER_MAX_LENGTH, contract = listOf(property("SourceSettings", "folder"))),
            "source.intervalMinutes" to range(StoredSource.INTERVAL_MINUTES, property("SourceSettings", "intervalMinutes")),
            "source.originalsBudgetMb" to range(StoredSource.BUDGET_MB, property("SourceSettings", "originalsBudgetMb")),
            "sources.count" to Limit(max = StoredSource.MAX_SOURCES),
            "photo.comment" to Limit(maxLength = Comments.MAX_CODE_POINTS, contract = listOf(property("Photo", "comment"))),
            "album.level" to Limit(maxLength = PhotoLibrary.MAX_ALBUM_LEVEL),
            "album.path" to Limit(maxLength = PhotoLibrary.MAX_ALBUM_PATH),
            "device.name" to
                Limit(
                    maxLength = DEVICE_NAME_MAX_LENGTH,
                    // Not in `PairingRequest`: the frame shortens a longer name.
                    contract = listOf(property("ClientUpdate", "name")),
                ),
            "pairing.code" to Limit(length = PairingManager.CODE_LENGTH),
            "places.query" to
                Limit(
                    minLength = PlaceIndex.QUERY_LENGTH.first,
                    maxLength = PlaceIndex.QUERY_LENGTH.last,
                    contract = listOf(queryParameter("/places", "q")),
                ),
            "places.limit" to range(PlaceIndex.LIMIT, queryParameter("/places", "limit")),
            // Design decision 8 of `video-support`; the contract names it only in the upload's description.
            "media.videoBytes" to Limit(max = Math.toIntExact(MediaEngine.MAX_VIDEO_BYTES)),
        )
    }

    @Test
    fun `The fixture names every limit and nothing else`() {
        assertEquals(
            limits.keys.sorted(),
            fixture
                .propertyNames()
                .asSequence()
                .toList()
                .sorted(),
        )
    }

    @Test
    fun `Each limit of the fixture is the frame's constant and the contract's`() {
        for ((name, limit) in limits) {
            val entry = fixture.path(name)

            fun value(key: String): Int? = entry.path(key).takeIf { it.isNumber }?.asInt()
            assertEquals(limit.min, value("min"), "$name: min")
            assertEquals(limit.max, value("max"), "$name: max")
            assertEquals(limit.minLength, value("minLength"), "$name: minLength")
            assertEquals(limit.maxLength, value("maxLength"), "$name: maxLength")
            assertEquals(limit.length, value("length"), "$name: length")
            for (node in limit.contract) {
                if (limit.min != null) assertEquals(limit.min, node.path("minimum").asInt(), "$name: contract minimum")
                if (limit.max != null) assertEquals(limit.max, node.path("maximum").asInt(), "$name: contract maximum")
                if (limit.minLength != null) assertEquals(limit.minLength, node.path("minLength").asInt(), "$name: contract minLength")
                if (limit.maxLength != null) assertEquals(limit.maxLength, node.path("maxLength").asInt(), "$name: contract maxLength")
            }
        }
    }

    @Test
    fun `The windows of a day are the contract's maxItems`() {
        val max = fixture.path("settings.displaySchedule.week.windows").path("max").asInt()
        assertEquals(max, property("DisplayDay", "windows").path("maxItems").asInt())
        assertEquals(max, property("DisplayDayPatch", "windows").path("maxItems").asInt())
    }

    @Test
    fun `The code length is the contract's pattern`() {
        val pattern = property("PairingRequest", "code").path("pattern").asString()
        assertEquals("^[0-9]{${fixture.path("pairing.code").path("length").asInt()}}$", pattern)
    }
}
