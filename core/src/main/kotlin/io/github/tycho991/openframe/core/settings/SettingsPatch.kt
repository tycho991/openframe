package io.github.tycho991.openframe.core.settings

import io.github.tycho991.openframe.core.http.JsonFields
import io.github.tycho991.openframe.core.singleLine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** Result of a change: new settings and the errors per field. */
data class PatchResult(
    val settings: Settings,
    val errors: Map<String, String>,
)

/**
 * Applies a partial change as JSON to [Settings] and validates every field.
 * The same logic loads stored values over the defaults so that
 * missing or invalid values keep their default after an update.
 */
object SettingsPatch {
    fun apply(
        base: Settings,
        patch: JsonObject,
    ): PatchResult {
        val errors = LinkedHashMap<String, String>()
        var s = base
        for ((key, value) in patch) {
            when (key) {
                "name" -> {
                    string(value, key, errors)?.let(::singleLine)?.let {
                        if (it.isEmpty() || it.length > Settings.NAME_MAX_LENGTH) {
                            errors[key] = "1 to ${Settings.NAME_MAX_LENGTH} characters"
                        } else {
                            s = s.copy(name = it)
                        }
                    }
                }

                "intervalSeconds" -> {
                    JsonFields.int(value, key, Settings.INTERVAL_SECONDS, errors)?.let { s = s.copy(intervalSeconds = it) }
                }

                "order" -> {
                    enum(value, key, Order.serializer(), errors)?.let { s = s.copy(order = it) }
                }

                "transition" -> {
                    enum(value, key, Transition.serializer(), errors)?.let { s = s.copy(transition = it) }
                }

                "transitionDurationMs" -> {
                    JsonFields.int(value, key, Settings.TRANSITION_DURATION_MS, errors)?.let { s = s.copy(transitionDurationMs = it) }
                }

                "fillMode" -> {
                    enum(value, key, FillMode.serializer(), errors)?.let { s = s.copy(fillMode = it) }
                }

                "orientation" -> {
                    enum(value, key, Orientation.serializer(), errors)?.let { s = s.copy(orientation = it) }
                }

                "clock" -> {
                    s = s.copy(clock = applyClock(s.clock, value, errors))
                }

                "caption" -> {
                    s = s.copy(caption = applyCaption(s.caption, value, errors))
                }

                "language" -> {
                    enum(value, key, FrameLanguage.serializer(), errors)?.let { s = s.copy(language = it) }
                }

                "cacheBudgetMb" -> {
                    JsonFields.int(value, key, Settings.CACHE_BUDGET_MB, errors)?.let { s = s.copy(cacheBudgetMb = it) }
                }

                "displaySchedule" -> {
                    s = s.copy(displaySchedule = applyDisplaySchedule(s.displaySchedule, value, errors))
                }

                "autoUpdateCheck" -> {
                    JsonFields.bool(value, key, errors)?.let { s = s.copy(autoUpdateCheck = it) }
                }

                "brightness" -> {
                    s = s.copy(brightness = applyBrightness(s.brightness, value, errors))
                }

                "videoSound" -> {
                    JsonFields.bool(value, key, errors)?.let { s = s.copy(videoSound = it) }
                }

                else -> {
                    errors[key] = "Unknown field"
                }
            }
        }
        return PatchResult(s, errors)
    }

    private fun applyClock(
        base: ClockSettings,
        value: JsonElement,
        errors: MutableMap<String, String>,
    ): ClockSettings {
        if (value !is JsonObject) {
            errors["clock"] = "Expected an object"
            return base
        }
        var c = base
        for ((key, v) in value) {
            val path = "clock.$key"
            when (key) {
                "enabled" -> JsonFields.bool(v, path, errors)?.let { c = c.copy(enabled = it) }
                "position" -> enum(v, path, Corner.serializer(), errors)?.let { c = c.copy(position = it) }
                "sizePercent" -> JsonFields.int(v, path, Settings.CLOCK_SIZE_PERCENT, errors)?.let { c = c.copy(sizePercent = it) }
                "format" -> enum(v, path, ClockFormat.serializer(), errors)?.let { c = c.copy(format = it) }
                else -> errors[path] = "Unknown field"
            }
        }
        return c
    }

    private fun applyCaption(
        base: CaptionSettings,
        value: JsonElement,
        errors: MutableMap<String, String>,
    ): CaptionSettings {
        if (value !is JsonObject) {
            errors["caption"] = "Expected an object"
            return base
        }
        var c = base
        for ((key, v) in value) {
            val path = "caption.$key"
            when (key) {
                "albumTitle" -> JsonFields.bool(v, path, errors)?.let { c = c.copy(albumTitle = it) }
                "place" -> JsonFields.bool(v, path, errors)?.let { c = c.copy(place = it) }
                "position" -> enum(v, path, Corner.serializer(), errors)?.let { c = c.copy(position = it) }
                else -> errors[path] = "Unknown field"
            }
        }
        return c
    }

    private fun applyDisplaySchedule(
        base: DisplayScheduleSettings,
        value: JsonElement,
        errors: MutableMap<String, String>,
    ): DisplayScheduleSettings {
        if (value !is JsonObject) {
            errors["displaySchedule"] = "Expected an object"
            return base
        }
        var d = base
        for ((key, v) in value) {
            val path = "displaySchedule.$key"
            when (key) {
                "enabled" -> JsonFields.bool(v, path, errors)?.let { d = d.copy(enabled = it) }
                "weekdays" -> d = d.copy(weekdays = applyWindow(d.weekdays, v, path, errors))
                "weekend" -> d = d.copy(weekend = applyWindow(d.weekend, v, path, errors))
                "wakeMinutes" -> JsonFields.int(v, path, DisplayScheduleSettings.WAKE_MINUTES, errors)?.let { d = d.copy(wakeMinutes = it) }
                "dimLevel" -> JsonFields.int(v, path, DisplayScheduleSettings.DIM_LEVEL, errors)?.let { d = d.copy(dimLevel = it) }
                "dimMode" -> enum(v, path, DimMode.serializer(), errors)?.let { d = d.copy(dimMode = it) }
                "place" -> if (v is JsonNull) d = d.copy(place = null) else place(v, path, errors)?.let { d = d.copy(place = it) }
                else -> errors[path] = "Unknown field"
            }
        }
        // Checked on the schedule after the change, so that the mode and a place can come in one change.
        if (d.dimMode == DimMode.SUN && d.place == null) {
            val field = if ("dimMode" in value) "displaySchedule.dimMode" else "displaySchedule.place"
            errors.putIfAbsent(field, "The dim mode sun needs a place")
            d = d.copy(dimMode = base.dimMode, place = base.place)
        }
        return d
    }

    /** A whole place; each wrong field is named, e.g. `displaySchedule.place.latitude`. */
    private fun place(
        value: JsonElement,
        path: String,
        errors: MutableMap<String, String>,
    ): FramePlace? {
        if (value !is JsonObject) {
            errors[path] = "Expected an object or null"
            return null
        }
        val before = errors.size
        value.keys.filter { it !in PLACE_FIELDS }.forEach { errors["$path.$it"] = "Unknown field" }
        val name = text(value["name"], "$path.name", 1, nullable = false, errors)
        val region = text(value["region"], "$path.region", 0, nullable = true, errors)
        val country = text(value["country"], "$path.country", 0, nullable = true, errors)
        val code = value["countryCode"]
        val countryCode =
            when {
                code is JsonNull -> {
                    null
                }

                code is JsonPrimitive && code.isString && FramePlace.COUNTRY_CODE.matches(code.content) -> {
                    code.content
                }

                else -> {
                    errors["$path.countryCode"] = "Expected two capital letters or null"
                    null
                }
            }
        val latitude = degrees(value["latitude"], "$path.latitude", FramePlace.LATITUDE, errors)
        val longitude = degrees(value["longitude"], "$path.longitude", FramePlace.LONGITUDE, errors)
        if (errors.size > before || name == null || latitude == null || longitude == null) return null
        return FramePlace(name, region, country, countryCode, latitude, longitude)
    }

    /** A text of [minLength] to [FramePlace.NAME_MAX_LENGTH] characters, or `null` where [nullable]. */
    private fun text(
        value: JsonElement?,
        key: String,
        minLength: Int,
        nullable: Boolean,
        errors: MutableMap<String, String>,
    ): String? {
        if (nullable && value is JsonNull) return null
        val t = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        val length = t?.codePointCount(0, t.length)
        if (t == null || length == null || length < minLength || length > FramePlace.NAME_MAX_LENGTH) {
            errors[key] = "Expected a text of $minLength to ${FramePlace.NAME_MAX_LENGTH} characters${if (nullable) " or null" else ""}"
            return null
        }
        return t
    }

    private fun degrees(
        value: JsonElement?,
        key: String,
        range: IntRange,
        errors: MutableMap<String, String>,
    ): Double? {
        val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        if (n == null || n.isNaN() || n < range.first || n > range.last) {
            errors[key] = "Expected a number from ${range.first} to ${range.last}"
            return null
        }
        return n
    }

    private fun applyWindow(
        base: DisplayWindow,
        value: JsonElement,
        path: String,
        errors: MutableMap<String, String>,
    ): DisplayWindow {
        if (value !is JsonObject) {
            errors[path] = "Expected an object"
            return base
        }
        var w = base
        for ((key, v) in value) {
            val p = "$path.$key"
            when (key) {
                "on" -> time(v, p, errors)?.let { w = w.copy(on = it) }
                "off" -> time(v, p, errors)?.let { w = w.copy(off = it) }
                "dim" -> if (v is JsonNull) w = w.copy(dim = null) else time(v, p, errors)?.let { w = w.copy(dim = it) }
                else -> errors[p] = "Unknown field"
            }
        }
        // Checked against the window after the change, so that moving the off time alone can make the dim time invalid.
        if (!w.dimFits()) {
            errors.putIfAbsent("$path.dim", "Expected a time after the on time and before the off time")
            w = w.copy(dim = null)
        }
        return w
    }

    private fun applyBrightness(
        base: BrightnessSettings,
        value: JsonElement,
        errors: MutableMap<String, String>,
    ): BrightnessSettings {
        if (value !is JsonObject) {
            errors["brightness"] = "Expected an object"
            return base
        }
        var b = base
        for ((key, v) in value) {
            val path = "brightness.$key"
            when (key) {
                "mode" -> enum(v, path, BrightnessMode.serializer(), errors)?.let { b = b.copy(mode = it) }
                "level" -> JsonFields.int(v, path, BrightnessSettings.LEVEL, errors)?.let { b = b.copy(level = it) }
                else -> errors[path] = "Unknown field"
            }
        }
        return b
    }

    private fun time(
        value: JsonElement,
        key: String,
        errors: MutableMap<String, String>,
    ): String? {
        val t = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (t == null || !DisplayWindow.TIME.matches(t)) {
            errors[key] = "Expected a time HH:MM from 00:00 to 23:59"
            return null
        }
        return t
    }

    private fun string(
        value: JsonElement,
        key: String,
        errors: MutableMap<String, String>,
    ): String? {
        if (value is JsonPrimitive && value.isString) return value.content
        errors[key] = "Expected a text"
        return null
    }

    private fun <E : Enum<E>> enum(
        value: JsonElement,
        key: String,
        serializer: KSerializer<E>,
        errors: MutableMap<String, String>,
    ): E? {
        if (value is JsonPrimitive && value.isString) {
            runCatching { Json.decodeFromJsonElement(serializer, value) }.getOrNull()?.let { return it }
        }
        val names = (0 until serializer.descriptor.elementsCount).map { serializer.descriptor.getElementName(it) }
        errors[key] = "Allowed: ${names.joinToString()}"
        return null
    }

    private val PLACE_FIELDS = setOf("name", "region", "country", "countryCode", "latitude", "longitude")
}
