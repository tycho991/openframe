package io.github.tycho991.openframe.core.library

import io.github.tycho991.openframe.core.platform.GeoPoint
import io.github.tycho991.openframe.core.platform.MediaType
import io.github.tycho991.openframe.core.platform.SkipReason
import io.github.tycho991.openframe.core.store.JsonStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.security.MessageDigest

/**
 * A photo or video in the index ([mediaType]; the word "photo" stays in names for both). Paths are relative to the
 * source's folder, separated by `/`.
 */
@Serializable
data class PhotoEntry(
    val id: String,
    val source: String,
    val path: String,
    val width: Int,
    val height: Int,
    /** Capture date from EXIF, falling back to the file date. */
    val takenAtMs: Long,
    val fileSize: Long,
    val modifiedMs: Long,
    /** Increases with every change of the file so that caches become invalid. */
    val version: Int,
    val hidden: Boolean = false,
    /** The ETag of the file on the server for photos of a remote source, `null` for local photos. */
    val etag: String? = null,
    /** The photo's own section, `null` if the fill mode applies. Stored only when set. */
    val crop: Crop? = null,
    /** The photo's comment, normalized ([Comments.normalize]); `null` without one. */
    val comment: String? = null,
    /** The valid GPS position from EXIF, `null` without one or before [metadataVersion] says it was read. */
    val gps: GeoPoint? = null,
    /**
     * Which metadata has been read from the file: [METADATA_VERSION] for every entry this build creates or reads; 0 in
     * an index of a build that did not read the GPS position, which [MetadataBackfill] then reads once.
     */
    val metadataVersion: Int = 0,
    /**
     * The [version] whose rendering crashed the decoder (spec `photo-library`, "Quarantined photos"); `null` if none.
     * Older builds ignore it. A new version of the file no longer matches, which lifts the quarantine.
     */
    val quarantinedVersion: Int? = null,
    /** Photo or video; an index of a build before videos holds only photos and loads as such. */
    val mediaType: MediaType = MediaType.PHOTO,
    /** The length of a video in milliseconds, `null` for a photo. */
    val durationMs: Long? = null,
    /**
     * The rotation stored in a video, clockwise in degrees (0, 90, 180, 270; `MediaInfo.rotation`); [width] and [height]
     * already include it. The display turns the playing video by it where the platform does not. 0 for a photo and in an
     * index of a build before it. Not part of the API.
     */
    val rotation: Int = 0,
    /**
     * The item's own rotation, clockwise in degrees (0, 90, 180, 270), on top of the EXIF orientation of a photo or the
     * [rotation] stored in a video; the API's `rotation` (design decision 1 of `rotate-photos`). Set by the user, kept
     * only here and never written to the file. [width] and [height] do not include it; [shownWidth] and [shownHeight]
     * do, and so does [crop]. 0 in an index of a build before it.
     */
    val turn: Int = 0,
) {
    val isVideo: Boolean get() = mediaType == MediaType.VIDEO

    /** Whether [turn] swaps width and height. */
    private val turnSwapsAxes: Boolean get() = turn % 180 == 90

    /** The width as the item is shown, after [turn]: what the API, the renderings and the presentation use. */
    val shownWidth: Int get() = if (turnSwapsAxes) height else width

    /** The height as the item is shown, after [turn]. */
    val shownHeight: Int get() = if (turnSwapsAxes) width else height

    /** This version is never rendered or shown; see [quarantinedVersion]. */
    val quarantined: Boolean get() = quarantinedVersion == version

    /** The folder path below the source's folder, `null` for photos directly in it. */
    val album: String? get() = AlbumPaths.parent(path)

    val name: String get() = path.substringAfterLast('/')

    /**
     * This new version of the file with the photo's own state taken from [current], the entry in the index when the
     * new version is applied: the hidden state, the comment, and the section and own rotation if the aspect ratio
     * stayed ([Crop.keepsShape]). Taken there and not from the entry before the probe or download, so a change saved
     * meanwhile (`PATCH /photos`) is not lost.
     */
    fun withStateOf(current: PhotoEntry?): PhotoEntry {
        if (current == null) return this
        val keeps = Crop.keepsShape(current, width, height)
        return copy(
            hidden = current.hidden,
            comment = current.comment,
            crop = current.crop?.takeIf { keeps },
            turn = if (keeps) current.turn else 0,
        )
    }

    companion object {
        /** The current [metadataVersion]: 1 means the GPS position has been read. */
        const val METADATA_VERSION = 1

        /** Stable ID from source and relative path. */
        fun idFor(
            source: String,
            path: String,
        ): String {
            val sha1 = MessageDigest.getInstance("SHA-1").digest(path.toByteArray(Charsets.UTF_8))
            return "$source-" + sha1.joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * A file with an image or video extension that could not be accepted. A reason that is not [SkipReason.legacy] is stored as
 * `CORRUPT` with `detail`, and a reason this build does not know loads as `CORRUPT`, so builds before and after a new
 * reason read each other's index (design decision 3 of `crash-resilience`).
 */
@Serializable(with = SkippedFileSerializer::class)
data class SkippedFile(
    val source: String,
    val path: String,
    val reason: SkipReason,
    val fileSize: Long,
    val modifiedMs: Long,
    /**
     * The version code of the build that skipped the file; `null` for an entry from before `recheck-skipped-after-update`
     * or an unknown version. [LibraryEdit.skip] sets it (design decision 1 of `recheck-skipped-after-update`).
     */
    val appVersionCode: Long? = null,
)

@Serializable
private class StoredSkippedFile(
    val source: String,
    val path: String,
    val reason: String,
    val detail: String? = null,
    val fileSize: Long,
    val modifiedMs: Long,
    val appVersionCode: Long? = null,
)

internal object SkippedFileSerializer : KSerializer<SkippedFile> {
    private val stored = StoredSkippedFile.serializer()
    override val descriptor: SerialDescriptor = SerialDescriptor("SkippedFile", stored.descriptor)

    override fun serialize(
        encoder: Encoder,
        value: SkippedFile,
    ) {
        val reason = value.reason
        val (name, detail) = if (reason.legacy) reason.name to null else SkipReason.CORRUPT.name to reason.apiName
        encoder.encodeSerializableValue(
            stored,
            StoredSkippedFile(value.source, value.path, name, detail, value.fileSize, value.modifiedMs, value.appVersionCode),
        )
    }

    override fun deserialize(decoder: Decoder): SkippedFile {
        val s = decoder.decodeSerializableValue(stored)
        val reason =
            s.detail?.let(SkipReason::ofApiName)
                ?: SkipReason.entries.firstOrNull { it.legacy && it.name == s.reason }
                ?: SkipReason.CORRUPT
        return SkippedFile(s.source, s.path, reason, s.fileSize, s.modifiedMs, s.appVersionCode)
    }
}

/** Album paths: folder paths below a source's folder, levels separated by `/`. */
object AlbumPaths {
    /** The path without its last level, `null` at the top level. */
    fun parent(path: String): String? = path.substringBeforeLast('/', "").ifEmpty { null }

    /** `a/b/c` → `a`, `a/b`, `a/b/c`. */
    fun withAncestors(album: String): List<String> = album.indices.filter { album[it] == '/' }.map { album.substring(0, it) } + album

    /** Whether [album] is [branch] or one of its sub-albums. Called per photo, so it builds no strings. */
    fun inBranch(
        album: String?,
        branch: String,
    ): Boolean =
        album != null &&
            album.startsWith(branch) &&
            (album.length == branch.length || album[branch.length] == '/')

    /** The album's own setting from [states], otherwise its parent's; a top-level album is visible. */
    fun isHidden(
        states: Map<String, Boolean>,
        album: String,
    ): Boolean {
        var path: String? = album
        while (path != null) {
            states[path]?.let { return it }
            path = parent(path)
        }
        return false
    }

    /**
     * [paths] in tree order: level by level, each case-insensitive and then exact, so a sub-album
     * comes right after its parent, before a sibling such as `a b` after `a` or `a` after `A`.
     * Each path is split once, since a library can have thousands of albums.
     */
    fun sorted(paths: Collection<String>): List<String> {
        class Key(
            val path: String,
        ) {
            val levels = path.split('/')
            val lower = levels.map { it.lowercase() }
        }
        return paths
            .map(::Key)
            .sortedWith { a, b ->
                for (i in 0 until minOf(a.levels.size, b.levels.size)) {
                    val c = a.lower[i].compareTo(b.lower[i]).takeIf { it != 0 } ?: a.levels[i].compareTo(b.levels[i])
                    if (c != 0) return@sortedWith c
                }
                a.levels.size - b.levels.size
            }.map { it.path }
    }

    /** [states] without the entries that equal what the album would inherit anyway. */
    fun normalized(states: Map<String, Boolean>): Map<String, Boolean> {
        val kept = sortedMapOf<String, Boolean>()
        // Parents come before their children in tree order, so the inherited state is final when a child is looked at.
        for (path in sorted(states.keys)) {
            val hidden = states.getValue(path)
            val inherited = parent(path)?.let { isHidden(kept, it) } ?: false
            if (hidden != inherited) kept[path] = hidden
        }
        return kept
    }
}

@Serializable
data class StoredIndex(
    val photos: List<PhotoEntry> = emptyList(),
    /** The paths stored as hidden in [albumStates], kept so that an older build still hides them. */
    val hiddenAlbums: Set<String> = emptySet(),
    /** Album path → hidden, only where it differs from what the album inherits. `null` in an index of the previous format. */
    val albumStates: Map<String, Boolean>? = null,
    val skipped: List<SkippedFile> = emptyList(),
    val libraryVersion: Long = 0,
)

/** An album with the photos of its whole branch. */
class Album(
    val name: String,
    val count: Int,
    /** Photos of the branch for which [Library.isVisible] is true; quarantine does not count. */
    val visibleCount: Int,
    /** The newest photo of the branch that is not quarantined, the cover image; `null` if all are. */
    val newest: PhotoEntry?,
    /** Effective state, by its own setting or inherited. */
    val hidden: Boolean,
    /** A sub-album with a setting of its own, which differs from its parent's state by the invariant of [LibraryEdit.setAlbumHidden]. */
    val overridesParent: Boolean,
)

/** Number of photos and of those for which [Library.isVisible] is true. */
data class AlbumCounts(
    val count: Int,
    val visibleCount: Int,
)

/** Immutable state of the library. */
class Library(
    val photos: Map<String, PhotoEntry>,
    /** Album path → hidden, only where it differs from what the album inherits. */
    val albumStates: Map<String, Boolean>,
    val skipped: List<SkippedFile>,
    /** Changes with every change to the index, also across restarts. */
    val version: Long,
) {
    fun isVisible(photo: PhotoEntry): Boolean {
        val album = photo.album ?: return !photo.hidden
        return !photo.hidden && !(albums[album]?.hidden ?: AlbumPaths.isHidden(albumStates, album))
    }

    /**
     * Every album that holds a photo in its branch, in the tree order of [AlbumPaths.sorted], with counts, cover and
     * effective state, so [isVisible] is a map lookup.
     */
    val albums: Map<String, Album> get() = summary.albums

    /** The photos that belong to no album, from every source. */
    val noAlbum: AlbumCounts get() = summary.noAlbum

    private class Summary(
        val albums: Map<String, Album>,
        val noAlbum: AlbumCounts,
    )

    private class Branch {
        var count = 0
        var visibleCount = 0
        var newest: PhotoEntry? = null
    }

    /** The branches a photo of one album counts in (the album and its ancestors) and the album's effective state. */
    private class Folder(
        val branches: List<Branch>,
        val hidden: Boolean,
    )

    /**
     * One pass over the photos for [albums] and [noAlbum]. The effective state comes from [AlbumPaths.isHidden], once
     * per album path; [isVisible] must not be called here, since it reads [albums] and would re-enter this initializer.
     */
    private val summary: Summary by lazy {
        val branches = HashMap<String, Branch>()
        val folders = HashMap<String, Folder>()
        var noAlbumCount = 0
        var noAlbumVisible = 0
        for (photo in photos.values) {
            val album = photo.album
            if (album == null) {
                noAlbumCount++
                if (!photo.hidden) noAlbumVisible++
                continue
            }
            val folder =
                folders.getOrPut(album) {
                    Folder(AlbumPaths.withAncestors(album).map { branches.getOrPut(it, ::Branch) }, AlbumPaths.isHidden(albumStates, album))
                }
            val visible = !photo.hidden && !folder.hidden
            for (branch in folder.branches) {
                branch.count++
                if (visible) branch.visibleCount++
                if (photo.quarantined) continue
                val current = branch.newest
                if (current == null || DATE_ORDER.compare(photo, current) > 0) branch.newest = photo
            }
        }
        val albums =
            AlbumPaths.sorted(branches.keys).associateWith { path ->
                val branch = branches.getValue(path)
                Album(
                    name = path,
                    count = branch.count,
                    visibleCount = branch.visibleCount,
                    newest = branch.newest,
                    hidden = folders[path]?.hidden ?: AlbumPaths.isHidden(albumStates, path),
                    overridesParent = path in albumStates && AlbumPaths.parent(path) != null,
                )
            }
        Summary(albums, AlbumCounts(noAlbumCount, noAlbumVisible))
    }

    /** All photos by capture date ascending, by path on a tie. Computed once per state. */
    val byDate: List<PhotoEntry> by lazy { photos.values.sortedWith(DATE_ORDER) }

    /** All photos by path ascending. */
    val byName: List<PhotoEntry> by lazy { photos.values.sortedWith(NAME_ORDER) }

    /**
     * The photos the slideshow shows, by capture date: visible and not quarantined. [isVisible] leaves quarantine
     * out, so that the API does not report a quarantined photo as hidden.
     */
    val visible: List<PhotoEntry> by lazy { byDate.filter { isVisible(it) && !it.quarantined } }

    companion object {
        val EMPTY = Library(emptyMap(), emptyMap(), emptyList(), 0)
        val DATE_ORDER: Comparator<PhotoEntry> = compareBy<PhotoEntry> { it.takenAtMs }.thenBy { it.path }.thenBy { it.id }
        val NAME_ORDER: Comparator<PhotoEntry> = compareBy<PhotoEntry> { it.path.lowercase() }.thenBy { it.path }.thenBy { it.id }
    }
}

/**
 * Changes to a state, collected and then applied as a new state. Photos leave it only through [remove] and [skip], which
 * record their IDs, so [PhotoIndexStore] reports what left without comparing the whole map.
 */
class LibraryEdit internal constructor(
    from: Library,
    /** The version code every entry of [skip] is stored with, see [PhotoIndexStore]. */
    private val appVersionCode: Long? = null,
) {
    private val photos = from.photos.toMutableMap()
    internal val albumStates = from.albumStates.toMutableMap()
    internal val skipped = from.skipped.associateBy { it.source to it.path }.toMutableMap()

    /** The IDs that [remove] and [skip] took out; some may have come back with [put]. */
    internal val takenOut = HashSet<String>()

    /**
     * The image version for an entry that is new in the index (design decision 5 of `library-performance`): the library
     * version before this edit plus 1. Every edit raises the library version, and no entry's version is above it, so no
     * earlier entry of the same ID ever had this one.
     */
    val newVersion: Int = (from.version + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** The version for [entry] in place of [current], the entry in this edit: [newVersion] if there is none, else one more. */
    fun versionFor(current: PhotoEntry?): Int =
        if (current ==
            null
        ) {
            newVersion
        } else {
            (current.version.toLong() + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

    fun get(id: String): PhotoEntry? = photos[id]

    /** Every entry, read only. */
    fun all(): Collection<PhotoEntry> = photos.values.toList()

    internal fun photoMap(): Map<String, PhotoEntry> = photos

    fun put(entry: PhotoEntry) {
        photos[entry.id] = entry
        skipped.remove(entry.source to entry.path)
    }

    fun remove(id: String): PhotoEntry? = photos.remove(id)?.also { takenOut += id }

    /** Takes the file out of the library and remembers it as skipped by the running version. */
    fun skip(file: SkippedFile) {
        val id = PhotoEntry.idFor(file.source, file.path)
        if (photos.remove(id) != null) takenOut += id
        skipped[file.source to file.path] = file.copy(appVersionCode = appVersionCode)
    }

    fun unskip(
        source: String,
        path: String,
    ) {
        skipped.remove(source to path)
    }

    fun skipped(source: String): List<SkippedFile> = skipped.values.filter { it.source == source }

    fun entries(source: String): List<PhotoEntry> = photos.values.filter { it.source == source }

    /**
     * Makes [hidden] the state of the album's whole branch: the settings of all its sub-albums are
     * removed, and the album keeps a setting of its own only if it differs from what it inherits.
     */
    fun setAlbumHidden(
        album: String,
        hidden: Boolean,
    ) {
        albumStates.keys.removeAll { it != album && AlbumPaths.inBranch(it, album) }
        val inherited = AlbumPaths.parent(album)?.let { AlbumPaths.isHidden(albumStates, it) } ?: false
        if (hidden == inherited) albumStates -= album else albumStates[album] = hidden
    }
}

/**
 * The index in memory. Every change yields a new [Library] state with a
 * new version, becomes visible immediately as [library] and is stored in batches.
 */
class PhotoIndexStore(
    private val store: JsonStore<StoredIndex>,
    /** Reports a failure of [onRemoved], which must not make an edit that is applied look failed. */
    private val log: io.github.tycho991.openframe.core.log.AppLog? = null,
    /**
     * The version code of the running build (`PlatformInfo.appVersionCode`), stored with every skipped file; `null` if
     * unknown, and then no skip is checked again because of the version.
     */
    private val appVersionCode: Long? = null,
    /**
     * Photos left the index (design decision 4 of `library-performance`): called after the new state is published,
     * inside the edit's lock, so reports come in the order of the edits, with the entries as they were. It only changes
     * memory and hands file work to a background thread; never called with an empty list.
     */
    private val onRemoved: (List<PhotoEntry>) -> Unit = {},
) {
    private val _library = MutableStateFlow(Library.EMPTY)

    val library: StateFlow<Library> = _library.asStateFlow()

    /** How often [edit] ran, for the tests that count edits instead of timing them. */
    @Volatile
    internal var edits = 0L
        private set

    fun load() {
        val stored = store.load() ?: StoredIndex()
        _library.value =
            Library(
                stored.photos.associateBy { it.id },
                // The previous format knew only hidden albums, which their sub-albums inherit. An older build
                // can have added a parent to paths this build wrote there, so redundant entries are dropped.
                AlbumPaths.normalized(stored.albumStates ?: stored.hiddenAlbums.associateWith { true }),
                stored.skipped,
                stored.libraryVersion,
            )
    }

    /**
     * Whether [skip] still holds for a file with [size] and [modifiedMs], so the file is neither opened nor downloaded
     * (design decision 2 of `recheck-skipped-after-update`). It holds while size and time are the same, unless its reason
     * is checked again ([SkipReason.recheckedAfterUpdate]) and either [recheck] asks for that (a sync on request) or the
     * entry was made by another version than the running one, which must be known.
     */
    fun skipHolds(
        skip: SkippedFile,
        size: Long,
        modifiedMs: Long,
        recheck: Boolean = false,
    ): Boolean {
        if (skip.fileSize != size || skip.modifiedMs != modifiedMs) return false
        if (!skip.reason.recheckedAfterUpdate) return true
        return !recheck && !staleByVersion(skip)
    }

    /**
     * Whether [skip] is checked again only because another version made it, for the log line of
     * `recheck-skipped-after-update` (design decision 4).
     */
    fun staleByVersion(skip: SkippedFile): Boolean =
        skip.reason.recheckedAfterUpdate && appVersionCode != null && skip.appVersionCode != appVersionCode

    /** Runs [block] and applies the result if something has changed. */
    @Synchronized
    fun <R> edit(block: (LibraryEdit) -> R): R {
        edits++
        val current = _library.value
        val edit = LibraryEdit(current, appVersionCode)
        val result = block(edit)
        val skipped = edit.skipped.values.sortedWith(compareBy({ it.source }, { it.path }))
        val photos = edit.photoMap()
        val changed = photos != current.photos || edit.albumStates != current.albumStates || skipped != current.skipped
        if (changed) {
            val next = Library(photos.toMap(), edit.albumStates.toSortedMap(), skipped, current.version + 1)
            _library.value = next
            store.save(
                StoredIndex(
                    photos = next.photos.values.sortedBy { it.path },
                    hiddenAlbums = next.albumStates.filterValues { it }.keys,
                    albumStates = next.albumStates,
                    skipped = next.skipped,
                    libraryVersion = next.version,
                ),
            )
            val removed = edit.takenOut.filter { it !in next.photos }.mapNotNull { current.photos[it] }
            if (removed.isNotEmpty()) {
                try {
                    onRemoved(removed)
                } catch (e: Exception) {
                    // The edit is applied and stored; only the cleanup of caches failed, which the next start completes.
                    log?.w("library", "Cleaning up after ${removed.size} removed photos failed", e)
                }
            }
        }
        return result
    }

    suspend fun flush() = store.flush()
}
