package io.github.tycho991.openframe.core.api

import io.github.tycho991.openframe.core.auth.ImageSigner
import io.github.tycho991.openframe.core.library.Library
import io.github.tycho991.openframe.core.library.PhotoEntry
import io.github.tycho991.openframe.core.library.PhotoLibrary
import io.github.tycho991.openframe.core.library.Presentation
import io.github.tycho991.openframe.core.library.RenderCache
import io.github.tycho991.openframe.core.places.PlaceIndex
import io.github.tycho991.openframe.core.platform.PlatformInfo
import io.github.tycho991.openframe.core.settings.SettingsRepository
import java.time.Instant

/** The `Photo` record of the API with its signed image URLs, for the photo list and the slideshow alike. */
class PhotoDtos(
    private val library: PhotoLibrary,
    private val settings: SettingsRepository,
    private val signer: ImageSigner,
    private val places: PlaceIndex,
    private val platform: PlatformInfo,
) {
    // The display URL carries the key of the shown window, so it changes with section, fill mode and format. Every
    // image URL of a turned item carries its turn, so a turn by 180° gives new URLs as well (design decision 8 of
    // rotate-photos). The signature is the requesting client's, so that its URLs stop working when its pairing is revoked.
    fun urls(
        entry: PhotoEntry,
        clientId: String,
        presentation: Presentation = library.cache.presentation(entry),
    ): ImageUrlsDto {
        val query = "v=${entry.version}&t=${signer.sign(entry.id, clientId)}"
        val base = "/api/v1/photos/${entry.id}/image?$query"
        val turn = if (entry.turn != 0) "&r=${entry.turn}" else ""
        return ImageUrlsDto(
            "$base&size=thumb$turn",
            "$base&size=display&p=${RenderCache.displayKey(presentation)}$turn",
            "$base&size=full$turn",
            if (entry.isVideo) "/api/v1/photos/${entry.id}/video?$query" else null,
        )
    }

    /**
     * The thumbnail URL of the trash entry [trashId], signed for the subject `trash/<trashId>`, so that the signature of
     * a photo never opens a trash entry and the other way round (design decision 10 of `paired-device-guards`).
     */
    fun trashThumbUrl(
        trashId: String,
        clientId: String,
    ): String = "/api/v1/trash/$trashId/thumb?t=${signer.sign(trashSubject(trashId), clientId)}"

    fun dto(
        entry: PhotoEntry,
        lib: Library,
        clientId: String,
    ): PhotoDto {
        val p = library.cache.presentation(entry)
        return PhotoDto(
            id = entry.id,
            mediaType = if (entry.isVideo) "video" else "photo",
            durationMs = entry.durationMs,
            source = entry.source,
            path = entry.path,
            album = entry.album,
            hidden = entry.hidden,
            visible = lib.isVisible(entry),
            quarantined = entry.quarantined,
            width = entry.shownWidth,
            height = entry.shownHeight,
            takenAt = Instant.ofEpochMilli(entry.takenAtMs).toString(),
            fileSize = entry.fileSize,
            version = entry.version,
            crop = entry.crop,
            rotation = entry.turn,
            presentation = PresentationDto(p.x, p.y, p.width, p.height, p.zoom),
            urls = urls(entry, clientId, p),
            comment = entry.comment,
            location =
                entry.gps?.let {
                    LocationDto(
                        it.lat,
                        it.lon,
                        places.placeName(
                            it.lat,
                            it.lon,
                            settings.settings.value.language
                                .locale(platform),
                        ),
                    )
                },
        )
    }

    /** The record of [entry] as the library has it now, so that an edited comment shows at once; [entry] itself if it is gone. */
    fun current(
        entry: PhotoEntry,
        clientId: String,
    ): PhotoDto {
        val lib = library.index.library.value
        return dto(lib.photos[entry.id] ?: entry, lib, clientId)
    }
}

/** The signed subject of a trash entry's thumbnail; a photo ID never contains `/`. */
fun trashSubject(trashId: String) = "trash/$trashId"
