# Tasks

The whole change goes into one implementation pull request, titled `feat: …`. Line references are to `main` at
f7eed0a; check them again before editing. The change touches only `:core`: no contract, no web UI, no `:android`. The
new `PhotoIndexStore` parameter defaults to `null`, so the existing constructions in tests stay as they are.

## 1. Stored version of a skip

- [ ] 1.1 In `core/.../library/PhotoIndex.kt`, add `appVersionCode: Long? = null` as the last field of `SkippedFile`
  (line 107) and of `StoredSkippedFile` (line 116). `SkippedFileSerializer` passes it both ways (design decision 1).
  Verify: in `PhotoIndexStoreTest`, a new test "A skip keeps the version that made it, and one without it loads with
  none" is green. It saves a skip with 1801, reloads it with 1801, and loads a stored entry without the field with
  `null`.
- [ ] 1.2 In the same test class, add "An older build reads a skip with a version". Decode an index that holds the
  new field with a `StoredIndex` copy that does not know it, the way `JsonStore` decodes (`ignoreUnknownKeys`).
  Verify: it loads, and source, path, reason, size and time are kept.

## 2. One rule in the index

- [ ] 2.1 In `core/.../platform/MediaEngine.kt`, give `SkipReason` (line 125) `val recheckedAfterUpdate: Boolean =
  false`, true for `UNSUPPORTED` and `CRASHED`, with KDoc naming spec `photo-library` › Skipped files after an
  update (design decision 3). Verify: `:core:compileKotlin` is green.
- [ ] 2.2 In `PhotoIndexStore` (line 431), add the constructor parameter `appVersionCode: Long? = null`.
  - `LibraryEdit.skip` stores each entry with it.
  - Add `fun skipHolds(skip: SkippedFile, size: Long, modifiedMs: Long): Boolean` as design decision 2 defines it,
    with KDoc.
  - In `FrameCore.kt` (line 231), pass `platform.appVersionCode`.

  Verify: `PhotoIndexStoreTest` › "A skip holds by size and time, and once more by version for unsupported and
  crashed" is green. It covers each reason, a running version of `null`, an entry of `null`, equal and different
  versions, and a changed size or time.

## 3. The scan and the sync use the rule

- [ ] 3.1 `LocalPhotoSource.scan` (line 118) uses `index.skipHolds(skip, facts.size, facts.modifiedMs)`.
  - Count the files whose skip no longer holds only because of the version.
  - If there are any, log once per scan: "N skipped files are checked again after the update" (design decision 4).

  Verify: `LocalPhotoSourceTest` gets these tests:
  - "After an update a clip skipped as unsupported is checked again and joins the library". The engine skips it with
    version 1800 and accepts it with 1801. The skip is gone, the photo is there, and the log line appears once.
  - "Still unsupported after an update: checked once, then left alone". A second scan with 1801 does not call the
    engine for it.
  - "A corrupt file is not checked again after an update".
  - "An entry without a version is checked once after the update".
  - "Without a known version nothing is checked again".
- [ ] 3.2 `RemoteSource.needsDownload` (line 323) and the large-video branch of `sync` (line 210) use `skipHolds`.
  `sync` logs the same line once per sync.

  Verify: `RemoteSourceTest` gets these tests:
  - "After an update a file skipped as unsupported is downloaded once more and joins the library".
  - "A file that crashed is fetched once after an update and stays crashed if it crashes again".
  - "An undecodable HEIC is fetched only up to its first bytes after an update". It covers `remote-sources` ›
    Undecodable formats are not downloaded › HEIC after an update.
  - "A large video is not fetched after an update".

  The existing tests "A file that cannot be decoded is skipped and not downloaded again" and "A file that crashes the
  decoder is skipped as crashed and not downloaded again" stay green with an unchanged version.

## 4. Checks

- [ ] 4.1 Run `./gradlew check`. Verify: green, including the API 21 check (no new JDK API).
- [ ] 4.2 `openspec validate recheck-skipped-after-update` ends with exit 0 and no warnings. Write a short "After
  implementation" section in `design.md` with any deviation. Verify: the section is there.

## Workflow follow-up

- Device row in the private device checklist: on the Frameo, after the update to the release with this change, the
  user's own clip of 1066 × 800 from the source leaves the list of skipped files and plays
  (`photo-library` › Skipped files after an update › Clip the new version plays).
- Close private finding 113 after the merge, with the pull request number.
- Archive the change after the release that contains it, and after `video-support` has been archived.
