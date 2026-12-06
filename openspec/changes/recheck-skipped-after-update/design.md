# Design

## Context

`SkippedFile` (`core/.../library/PhotoIndex.kt`) holds source, path, reason, size and modification time. It is stored
in `index.json` through `StoredSkippedFile`. Reasons that are not legacy are stored as `CORRUPT` with a `detail`, so
older builds can read them (design decision 3 of `crash-resilience`). `JsonStore` decodes with
`ignoreUnknownKeys = true`.

Three places decide that a skip still holds, each by comparing size and time:

- `LocalPhotoSource.scan` (line 118) leaves the file unopened.
- `RemoteSource.needsDownload` (line 323) does not download it.
- `RemoteSource.sync` (line 210) does not report a video over 1 GiB again.

Two places write skips: `LocalPhotoSource.apply` (line 178) and the result loop of `RemoteSource.sync` (line 275),
both through `LibraryEdit.skip`. A decoder crash reaches them as an `ImageException` with `CRASHED`.

The platform reports its version code as `PlatformInfo.appVersionCode` (`Long?`, `X*10000 + Y*100 + Z` on Android,
`null` where unknown). The JVM fake lets tests set it.

## Goals / Non-Goals

**Goals:**

- A file skipped because the device or the app could not handle it gets one more check after each update.
- A sync the user asks for checks these files of its source once more, without an update.
- One rule, decided in one place, for the scan and for the sync.
- No extra cost while the version stays the same: an unchanged scan still opens nothing.
- An index written by a build with this change stays readable by older builds, and the reverse.

**Non-Goals:**

- A button in the web UI to check a single skipped file again.
- Noticing an update of Android or of its decoders without an update of the app. "Sync now" covers this for
  sources.
- Checking the photo folder again on request. It has no "Sync now"; a file there can be copied again.
- Checking `corrupt` or `too_large` files again. Damage belongs to the file, and the limits are fixed numbers. Any
  change to the limits would come with its own change and can decide then.
- Quarantined photos (spec "Quarantined photos"). They already have a retry through the API.

## Decisions

### 1. The version travels with each entry

`SkippedFile` and `StoredSkippedFile` get `appVersionCode: Long? = null`, the version code of the build that made
the entry. An entry without it, written before this change or by an older build after a downgrade, counts as made by
another version.

Alternatives considered:

- **One version for the whole list in `StoredIndex`.** On a version change every entry would be marked stale at once.
  But a check that is cut short (a sync over its time limit, a scan stopped by the decoder becoming unavailable) would
  then need a second marker for what is left. Per entry, an entry is done once it carries the current version.
- **A probe revision in `:core`, raised by hand when the checks widen.** It would avoid checking again after updates
  that change nothing for these files. But it is easy to forget, and it misses changes outside the probe code, such as
  a dependency or a build setting. Rejected for now. Risks names it as a later refinement.

### 2. The index stamps and decides

`PhotoIndexStore` takes `appVersionCode: Long?` in its constructor. `FrameCore` passes `platform.appVersionCode`.

- **Stamp:** `LibraryEdit.skip` stores every entry with that version, so the sources do not have to know it.
- **Decide:** `PhotoIndexStore.skipHolds(skip, size, modifiedMs, recheck = false)` is true when all of these hold:
  - size and time are equal;
  - and one of these:
    - the reason is not one that is checked again after an update;
    - or `recheck` is false, and the running version is unknown or the entry carries the running version.

The three places of Context call `skipHolds` in place of their own comparison. For the large video in
`RemoteSource.sync` the answer is the same as today, because `too_large` is not checked again.

### 3. Which reasons

`SkipReason` gets `recheckedAfterUpdate: Boolean`, true for `UNSUPPORTED` and `CRASHED`.
- `unsupported` depends on the decoders and on the probe, and both change with the app.
- `crashed` may come from a decoder bug that a later probe avoids. A later version could, for example, treat a
  software HEVC decoder that crashes on some streams as not playable.
- A file that crashes the decoder again costs one restart of the `:decode` process per update. That process is built
  to survive this (`crash-resilience`).

### 4. One log line per source

The first scan or sync that checks entries again because of the version logs once per source: "N skipped files are
checked again after the update". Without it, a scan that suddenly opens files would be hard to explain in the log.
The line names the count, not the files.

### 5. "Sync now" checks again

`PhotoSource.scan` gets `recheckSkipped: Boolean = false`. `SourceScheduler` passes `true` when the sync answers a
request (`Wakes.request`, set by `requestSync`) and `false` for one on the schedule, after a change, after a network
change or as a retry. `RemoteSource` passes it to `skipHolds` as `recheck`. The entries it writes carry the current
version, so the next scheduled sync leaves them alone (`remote-sources` › Sync on request › Scheduled sync).
`LocalPhotoSource` ignores the parameter.

A request that finds a sync of the source already running starts nothing and checks nothing (`started` false). The
client can ask again when that sync has ended.

Alternatives considered:

- **Every sync checks again.** A frame that cannot play a 30 MB clip would download it every 20 minutes. Rejected.
- **Every sync, at most once a day per file.** It needs a time with each entry and still costs traffic without any
  sign that something changed. Rejected in favour of a check the user asks for.
- **A separate endpoint or a flag on `POST /sources/{id}/sync`.** It would need the contract, the web UI and Home
  Assistant to change. "Sync now" is already what a user presses when a file does not show.

### 6. Remote sources use their normal path

A file whose skip no longer holds is fetched like a changed file. It counts toward the sync's time limit, the budget
and the storage reserve as before. Files the sync does not reach in this run keep their old entry, are still stale,
and come next time. HEIC on Android 6 ends after its first bytes, as today (`remote-sources` › Undecodable formats
are not downloaded).

## Risks / Trade-offs

- [A source with many videos the frame cannot play downloads them all again after every update] → Bounded by what is
  skipped as `unsupported`, by the sync's time limit and by the storage reserve. On the reference frames it is a few
  clips of about 30 MB. If this becomes costly, a later change can store a fingerprint of the probe and the decoders
  with each entry and check again only when that changes (decision 1, alternatives).
- [The user presses "Sync now" often] → Each press downloads these files once. That cost is what the user asks for,
  and the description of `syncSource` says so.
- [A scan after the update takes longer] → Only the first one, only for these files. The decoder process limits each
  check as for a new file.
- [A downgrade drops the field, and the next upgrade checks the entries once more] → That costs only one more check
  each, which is acceptable.
- [Debug builds share the version code of their release] → Installing a debug build of the same version does not
  check again. Developers can change the file to get it checked.

## After implementation

- `PhotoIndexStore` takes `appVersionCode` before `onRemoved`, not as the last parameter, so the existing calls that pass
  `onRemoved` as a trailing lambda stay as they are. `FrameCore` passes both by position.
- Besides `skipHolds`, the index offers `staleByVersion(skip)`. The scan and the sync use it to count, for the log line of
  decision 4, the unchanged files that are checked again only because of the version. A remote source names itself in
  that line ("N skipped files of `<source>` are checked again after the update").
- The test "An undecodable HEIC is fetched only up to its first bytes after an update" sits in `HostileServerTest`, not
  in `RemoteSourceTest`. Only there does a real WebDAV server show how many bytes a download read.
- `npm run gen:api` changed nothing in `webadmin/src/lib/api/`: the generated types do not carry this description.
