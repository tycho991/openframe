# Proposal

## Why

A code review of `main` found seven errors in how the frame stores originals and renderings and how it talks to a
Nextcloud server. All were found by reading the code; the tests do not cover these cases.

1. Originals and renderings are written to a temporary file and renamed into place, but the data is not flushed to
   the storage before the rename. A power cut shortly after can leave a file of 0 bytes under the final name. The
   frame takes it as present: the original is never fetched again, the rendering is never made again, and a thumbnail
   of 0 bytes is sent to browsers that keep it for a year.
2. A sync that fetches the original of an unchanged photo again (the cache had removed it) puts back the index entry
   it read when the sync began. If the decoder crashed on that photo meanwhile, its quarantine is undone; if the user
   retried a quarantined photo meanwhile, the quarantine comes back.
3. A download holds one of 16 locks that photos share by their ID for its whole length, up to 30 minutes. A rendering
   that needs the original of an unrelated photo with the same lock waits that long.
4. After a new login of a source the old app password is revoked on the server at once, but the new one is written to
   storage only about a second later. A power cut or a full storage in that window leaves the frame with a password
   the server no longer accepts.
5. A rendering that fails leaves its temporary file until the next start, outside the bytes the render cache counts.
6. A redirect during a sync may move to another port on the same host and carries the credentials there; the login
   flow refuses that.
7. A login answer of the right size but the wrong shape (an object where a text belongs) ends the request with an
   internal error, and the app password the user just approved is never revoked.

## What Changes

- Originals and renderings are flushed to the storage before they are renamed into place, and a file of 0 bytes
  counts as missing: an original is fetched again, a rendering made again.
- A sync that fetches the original of an unchanged photo keeps the quarantine as it is in the index when the result
  is applied.
- A download locks only its own photo, so renderings of other photos never wait for it.
- After a new login the new credentials are written to storage before the old app password is revoked; if writing
  fails, the old one is not revoked.
- A failed rendering removes its temporary file at once.
- A redirect during a sync stays on the port, except one from `http` to `https`.
- A malformed login answer ends the login with a protocol error, and the new app password is revoked.
- No new setting and no change to the API, the contract or the web UI.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `remote-sources`: new requirements "Originals survive a power cut", "Quarantine kept by a sync" and "A download
  holds up only its own photo".
- `photo-library`: new requirements "Renderings survive a power cut" and "No leftovers of failed renderings".
- `nextcloud-source`: new requirements "New credentials stored before the old are revoked", "Redirects of a sync stay
  on the port" and "Malformed login answers".

## Impact

- `core/.../nextcloud/DavFolder.kt`: flush the downloaded file before it is closed.
- `core/.../sources/OriginalsStore.kt`, `RemoteSource.kt`, `SourceOriginals.kt`: a 0-byte original counts as missing;
  a lock per photo ID instead of 16 shared ones; the quarantine of the current entry for an unchanged photo.
- `core/.../library/RenderCache.kt`: flush the rendering before the rename, delete the temporary file of a failed
  rendering, leave 0-byte files out of the index at start.
- `core/.../sources/SourceRegistry.kt`: flush the source list before revoking.
- `core/.../nextcloud/NextcloudHttp.kt`: compare the port of a redirect.
- `core/.../nextcloud/LoginFlow.kt`, `NextcloudConnector.kt`: read the answers without throwing on a wrong shape;
  revoke the new app password on any failure after the approval.
- Tests in `:core` for each point. No change to `:android`, the contract or the web UI.
