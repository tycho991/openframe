# Tasks

The whole change goes into one implementation pull request, titled `fix: …`. It touches only `:core`: no contract,
no `:android`, no web UI. Check the places named here against `main` before editing.

## 1. Files complete before the rename

- [x] 1.1 In `core/.../nextcloud/DavFolder.kt`, sync the downloaded file before it is closed; in
  `core/.../library/RenderCache.kt`, sync the `.tmp` before the rename (design decision 1). Verify: a test with a
  counting file-sync hook or a review of the call order; at least `RenderCacheTest` "A rendering is synced before it
  is renamed" through an injected sync function.
- [x] 1.2 Let `OriginalsStore.has` require more than 0 bytes, and let `RemoteSource.original` and `SourceOriginals`
  use it; leave 0-byte files out of the render cache's index at start and delete them (design decision 1). Verify:
  `OriginalsStoreTest` "An original of 0 bytes counts as missing", `RemoteSourceTest` "A rendering fetches an original
  of 0 bytes again", `RenderCacheTest` "A rendering of 0 bytes is dropped at start".

## 2. Quarantine kept by a sync

- [x] 2.1 In `RemoteSource.sync`, take `quarantinedVersion` from the entry in the index when the applied result has
  its version (design decision 2). Verify: `RemoteSourceTest` "A sync keeps a quarantine set while it ran" and "A sync
  keeps a retry made while it ran".

## 3. One lock per photo

- [x] 3.1 Replace the 16 shared locks of `RemoteSource` with a lock per photo ID that goes when unused (design decision
  3). Verify: `RemoteSourceTest` "A slow download holds up no other photo" (two IDs that shared a lock before; the
  second original arrives while the first download is held) and the existing tests for a single download per photo.

## 4. Credentials

- [x] 4.1 In `SourceRegistry.reconnect`, flush the source list after waiting for a running sync and revoke only if it
  succeeded (design decision 4). Verify: `SourceRegistryTest` "New credentials are stored before the old are revoked"
  and "No revocation when the sources cannot be written".

## 5. Failed renderings

- [x] 5.1 Delete the `.tmp` when `engine.render` throws (design decision 5). Verify: `RenderCacheTest` "A failed
  rendering leaves no temporary file".

## 6. Server answers

- [x] 6.1 In `NextcloudHttp.execute`, refuse a redirect to another port unless it goes from `http` to `https` (design
  decision 6). Verify: `HostileServerTest` or `NextcloudClientTest` "A redirect to another port is not followed" and
  "A redirect from http to https is followed".
- [x] 6.2 Read login answers with safe casts in `LoginFlow.kt` and revoke the new app password on any failure after
  the approval in `NextcloudConnector.pollLogin` (design decision 7). Verify: `LoginSecurityTest` or
  `NextcloudConnectorTest` "A malformed user answer revokes the new app password" and "A malformed start answer is a
  protocol error".

## 7. Checks

- [x] 7.1 `./gradlew check` is green, and `openspec validate core-storage-fixes` ends with exit 0 and without
  warnings.
