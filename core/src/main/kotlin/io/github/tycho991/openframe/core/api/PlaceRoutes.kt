package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.http.HttpException
import io.github.tycho991.openframe.core.http.HttpResponse
import io.github.tycho991.openframe.core.http.Router
import io.github.tycho991.openframe.core.places.PlaceIndex
import io.github.tycho991.openframe.core.platform.PlatformInfo
import io.github.tycho991.openframe.core.settings.SettingsRepository
import kotlinx.serialization.Serializable

@Serializable
data class PlaceResultDto(
    val name: String,
    val region: String?,
    val country: String?,
    val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
)

@Serializable
data class PlaceListDto(
    val places: List<PlaceResultDto>,
)

/**
 * `GET /api/v1/places` (spec `place-search`): the shipped places whose name starts with `q`, named in the frame's
 * language. The search runs on the HTTP worker; the first one loads the place data if no place name has yet.
 */
fun Router.placeRoutes(
    places: PlaceIndex,
    settings: SettingsRepository,
    platform: PlatformInfo,
) {
    get("/api/v1/places") { req ->
        val q = req.queryParam("q")?.trim() ?: throw HttpException.badRequest("q is required")
        val length = q.codePointCount(0, q.length)
        if (length !in PlaceIndex.QUERY_LENGTH) {
            throw HttpException.badRequest("q has ${PlaceIndex.QUERY_LENGTH.first} to ${PlaceIndex.QUERY_LENGTH.last} characters")
        }
        val limit =
            req.queryParam("limit")?.let {
                it.toIntOrNull()?.takeIf { n -> n in PlaceIndex.LIMIT }
                    ?: throw HttpException.badRequest("limit ${PlaceIndex.LIMIT.first} to ${PlaceIndex.LIMIT.last}")
            } ?: PlaceIndex.DEFAULT_LIMIT
        val hits =
            places.search(
                q,
                settings.settings.value.language
                    .locale(platform),
                limit,
            )
        HttpResponse.json(
            PlaceListDto.serializer(),
            PlaceListDto(hits.map { PlaceResultDto(it.name, it.region, it.country, it.countryCode, it.latitude, it.longitude) }),
        )
    }
}
