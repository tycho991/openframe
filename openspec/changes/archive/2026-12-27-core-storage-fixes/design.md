# Design

## Context

- `DavFolder.download` writes the original into `<id>.<ext>.part` and closes it; `OriginalsStore.commit` renames it.
  `RenderCache.render` lets the engine write `.<key>.tmp` and renames it. Neither calls `fsync`. `OriginalsStore.has`,
  `RemoteSource.original` and `SourceOriginals` test only `isFile`; the render cache lists every file at start with
  its size into its index.
- `RemoteSource.fetch` returns `previous`, the entry from the start of the sync, for an unchanged entity tag. When it
  is applied, `PhotoEntry.withStateOf(current)` takes over hidden state, comment, section and turn, but not
  `quarantinedVersion`.
- `RemoteSource` has `locks = Array(16)`, picked by the hash of the photo ID; `fetch` and `original` hold it for the
  whole download.
- `SourceRegistry.reconnect` stores the new connection through `SourceConfigStore`, whose `JsonStore` writes after a
  debounce of about one second, and starts the revocation of the old password at once (after a running sync).
- `RenderCache.render` deletes the `.tmp` when the rename fails or the job is dropped, not when `engine.render` throws.
- `NextcloudHttp.execute` follows a redirect when the host is the same and `https` is not left. `LoginOrigin` for the
  login also refuses another port under `https`.
- `OkHttpLoginFlow` reads answers with `.jsonObject` and `.jsonPrimitive`, which throw `IllegalArgumentException` for
  another element type. `NextcloudConnector.pollLogin` catches only `SourceException` and `HttpException`.

## Goals / Non-Goals

**Goals:**

- No file of 0 bytes is ever taken for an original or a rendering, and a power cut after a rename does not leave one.
- A sync never changes the quarantine of a photo whose file it did not change.
- A download holds up nothing but the photo it fetches.
- The frame never holds only revoked credentials.

**Non-Goals:**

- Syncing the folder after the rename. On a power cut before the folder entry reaches the storage the old state
  comes back (no file, or the old file), which the frame handles already.
- The writes of the JSON stores, which already use their own atomic file.
- Other parsers of server answers: `LoginFlow` is the only place in `:core` that reads a server's JSON with
  `.jsonObject` or `.jsonPrimitive`.

## Decisions

### 1. Flush with `FileDescriptor.sync()`, and treat 0 bytes as missing

`DavFolder` calls `output.fd.sync()` after the last write, inside the same local-write guard, so a failing sync is a
storage error like a failing write. `RenderCache` opens the `.tmp` the engine wrote with `FileOutputStream(tmp, true)`
and syncs it before the rename, so every engine, the Android one included, is covered without touching `:android`.
API 21 has `FileDescriptor.sync()`; no `java.nio.file`.

A 0-byte file counts as missing: `OriginalsStore.has` checks `length() > 0`, `RemoteSource.original` and
`SourceOriginals` go through `has`, and the render cache leaves 0-byte files out of its index at start and deletes
them. No image or video is ever 0 bytes long, so nothing real is lost.

### 2. Quarantine of the current entry for an unchanged version

When the sync applies a result whose version is that of the entry in the index (an unchanged photo), it takes
`quarantinedVersion` from that entry. A new version keeps `quarantinedVersion` from the draft (`null`), because a new
version lifts the quarantine anyway. `withStateOf` itself stays as it is: the local source and the trash call it
before the version is assigned.

### 3. One lock per photo ID

`RemoteSource` keeps a map from photo ID to a lock with a count of its users; the lock goes when the last user leaves.
The download of the sync and that of a rendering for the same photo still exclude each other; other photos never wait.
The map holds only the photos being fetched at the moment.

### 4. Flush the source list before revoking

The background job of `reconnect` waits for a running sync as before, then calls `SourceConfigStore.flush()`, and
revokes only if that succeeded. A failed flush logs a warning and keeps the old app password on the server: an unused
password is the lesser harm.

### 5. Delete the temporary file of a failed rendering

`engine.render` runs in a `try`; any `Throwable` deletes the `.tmp` and is thrown on.

### 6. Port of a redirect during a sync

A redirect keeps host and port. The only exception is a redirect from `http` to `https`, which may change the port
(the usual 80 → 443); `https` is never left, as before.

### 7. Malformed login answers

`OkHttpLoginFlow` reads with `as? JsonObject` and `as? JsonPrimitive`, so a wrong shape gives the existing protocol
error. `NextcloudConnector.pollLogin` revokes the new app password on any exception after the approval, not only on
`SourceException` and `HttpException`, and throws the unexpected one on.

## Risks / Trade-offs

- `fsync` costs time on slow flash: one per original and one per rendering, both on background threads. A rendering
  is written once and kept, so the cost is small next to the decoding.
- A server that redirects `https` to another port during a sync now fails the sync with a protocol error; the login
  already refuses such a server.
