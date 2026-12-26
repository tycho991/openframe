# Tasks

The whole change goes into one implementation pull request, titled `fix: …`. It touches `:android` and the README:
no contract, no `:core`, no web UI. Check the places named here against `main` before editing.

## 1. Device menu

- [ ] 1.1 In `DisplayActivity`, open every system screen of the device menu through one function that records the
  screen, starts it and withdraws the record with a warning when the start throws, and offer the entries for allowing
  device administration and for the brightness permission only when an activity resolves (design decision 1). Verify:
  `AndroidSettingsMenuTest` gets "No brightness entry without an activity for it" and "A refused start withdraws the
  record and keeps the slideshow".

## 2. Decoding process

- [ ] 2.1 In `RemoteMediaEngine`, record the calls in flight in `drop` and count a call in flight under the lock in
  `connection()` (design decision 2). Verify: `RemoteMediaEngineTest` gets "Calls in flight are repeated alone when a
  new call notices the death first".

## 3. Renderer

- [ ] 3.1 In `SlideRenderer`, let `refit` leave `generation` alone and refit after a swap to a bitmap of an old size
  (design decision 3). Verify: `SlideRendererTest` gets "A new view size during a decode still shows the new photo,
  fitted to the new size".

## 4. Notification

- [ ] 4.1 In `FrameApp`, give the restart intent a request code of its own (design decision 4). Verify: a test that the
  notification's content intent is not cancelled by `scheduleRestart` and `cancelRestart`.

## 5. HEVC

- [ ] 5.1 In `AndroidVideo.videoDecoder`, reject an HEVC track whose decoder decodes in software only (design decision
  5). Verify: `AndroidVideoTest` gets "HEVC with only a software decoder is unsupported" (name rule below API 29, and
  the probe answers `unsupported`), "HEVC with a hardware decoder plays" and "H.264 with a software decoder plays".

## 6. README

- [ ] 6.1 In the README's section "Videos", say that 1080p clips can stutter on frames with a weak GPU and that 720p is
  the safe choice there, and that HEVC needs a hardware decoder.

## 7. Checks

- [ ] 7.1 `./gradlew check` is green, and `openspec validate android-review-fixes` ends with exit 0 and without
  warnings.
- [ ] 7.2 Device row in the private device checklist: on the Android 5 tablet, an HEVC test clip at 1080p in the photo
  folder is skipped as "not supported", not "crashed", and logcat shows no crash of the decoding process.
- [ ] 7.3 Device row in the private device checklist: on the frame with an RK3126, an HEVC clip of at most 1024 × 1024
  is skipped as "not supported"; the device menu's entries for the display schedule and the brightness control still
  open their screens; after a restart of the display, a tap on the notification brings the slideshow back.
