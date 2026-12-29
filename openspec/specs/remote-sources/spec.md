# remote-sources Specification

## Purpose
Shows the photos of several remote places on the frame at the same time, each as a source of its own: what a source has in common whatever it connects to, how it is kept in step in the background, and what happens when it cannot be reached, the storage is short or it is removed. The kinds of source are specified in their own capabilities, for example `nextcloud-source`.

## Requirements

### Requirement: Several sources
The frame SHALL hold up to eight remote sources at the same time. Each SHALL have its own connection, settings, status, schedule, photos and original cache. Adding, changing, syncing or removing one source SHALL NOT change the photos of another. A ninth source SHALL be refused with 409 and the code `too_many_sources`.

#### Scenario: Two sources
- **WHEN** two sources are connected
- **THEN** the photos of both are in the library and each source has its own status

#### Scenario: Remove one of two
- **WHEN** one of two sources is removed
- **THEN** only its photos go; those of the other source and the local photos stay

#### Scenario: Ninth source
- **WHEN** eight sources exist and a client adds another
- **THEN** the API answers 409 with `too_many_sources`

### Requirement: Configuration
Each source SHALL have these settings: name, enabled, folder, subfolders included (default on), remove vanished photos (default on), interval in minutes (5 to 1,440, default 20) and a budget for originals (100 to 50,000 MB, default 2,000 MB). Invalid values SHALL be rejected naming the field; changes SHALL be partial and take effect without a restart. A value of the wrong JSON type, such as the string "true" for a switch, SHALL count as invalid.

#### Scenario: Interval too short
- **WHEN** a client sets the interval of a source to 2 minutes
- **THEN** the API answers 400 and names the interval field

#### Scenario: Change of the folder
- **WHEN** the folder of a source is changed
- **THEN** the next sync reads the new folder and removes the photos of the old one if removal is on

#### Scenario: Switch sent as text
- **WHEN** a client sets `enabled` of a source to the string "true"
- **THEN** the API answers 400 `validation_failed` naming the field `enabled`, and the source is unchanged

#### Scenario: Valid and invalid field together
- **WHEN** a client changes the name of a source and sends `includeSubfolders` as the string "false" in the same request
- **THEN** the API answers 400 naming `includeSubfolders`, and neither the name nor the switch changes

### Requirement: Folder before first sync
A source whose kind needs a choice of folder (an account) SHALL NOT list or download anything until one is chosen, and a request to sync SHALL be answered with 409. A source that already names its folder (a share link) SHALL sync from the start.

#### Scenario: Account without a folder
- **WHEN** an account has been connected and no folder is chosen
- **THEN** nothing is listed or downloaded, and a request to sync is answered with 409

#### Scenario: Share link
- **WHEN** a share link has been added
- **THEN** its photos are synced without choosing a folder

### Requirement: Sync of a folder
A sync SHALL list the source's folder (and its subfolders if included) and make the photos of the source match the image and video files found there. Formats are those of `photo-library`. The folder path below the source's folder SHALL be the album, as for local photos, so folders of the same path in different sources are one album. Other files SHALL be ignored.

#### Scenario: New photo
- **WHEN** a photo is added to the folder of a source and a sync runs
- **THEN** it is downloaded, enters the index and joins the slideshow

#### Scenario: Same album name in two sources
- **WHEN** two sources both have a folder `holiday` with photos
- **THEN** the photos of both belong to the album `holiday`

#### Scenario: Nested subfolders as sub-albums
- **WHEN** the folder of a source holds `holiday/2024/may/beach.jpg` and subfolders are included
- **THEN** the photo belongs to the album `holiday/2024/may`, a sub-album of `holiday/2024` and `holiday`

#### Scenario: Other files
- **WHEN** the folder of a source holds `notes.txt` and `clip.mp4`
- **THEN** `notes.txt` is ignored and `clip.mp4` is taken as a video

### Requirement: No repeated downloads
A photo whose ETag at the source is the same as at the last sync SHALL NOT be downloaded again. A changed ETag SHALL replace the photo, keep its ID and hidden state and raise its image version. A photo whose original was removed from the cache SHALL be fetched again when a rendering needs it, unless its source is in the state of rejected access, and by a sync only while the budget has room for it.

#### Scenario: Nothing changed
- **WHEN** a sync runs and no file at the source has changed
- **THEN** no photo is downloaded and the index stays the same

#### Scenario: Photo replaced at the source
- **WHEN** a photo is replaced at the source by another file of the same name
- **THEN** the frame downloads it, the photo keeps its ID and hidden state, and its image version increases

### Requirement: Vanished photos
If "remove vanished photos" is on for a source, photos that are no longer in its folder SHALL be removed from the index and from the caches after a sync that listed the folder completely. If it is off, they SHALL stay on the frame.

#### Scenario: Photo deleted at the source
- **WHEN** a photo is deleted at the source and a sync runs
- **THEN** it disappears from the frame

#### Scenario: Removal switched off
- **WHEN** "remove vanished photos" is off and a photo is deleted at the source
- **THEN** the photo stays on the frame

### Requirement: A failed sync loses nothing
A sync that fails, for example without network, with wrong credentials, with a withdrawn share or with a server error, SHALL leave the photos on the frame as they were. A listing that was not read completely SHALL NOT remove any photo. Photos that were downloaded before the failure MAY stay.

#### Scenario: Wi-Fi off
- **WHEN** the frame has no network while a sync is due
- **THEN** the slideshow keeps running with the photos it has and the status of the source shows the error

#### Scenario: Share withdrawn
- **WHEN** the owner deletes a share link that the frame uses and a sync runs
- **THEN** the photos stay on the frame and the status of the source says that the share was not found

### Requirement: Schedule and retry
The frame SHALL sync every enabled source shortly after start and then every configured interval. After a failed sync of a source it SHALL try that source again after 60 seconds, then after doubling delays, never later than its interval, except for rejected access and for a server that asks to wait. A success SHALL end the delays. A sync of a source SHALL NOT start while another of the same source is running, and a failing source SHALL NOT delay the others.

#### Scenario: Frame starts before the network is up
- **WHEN** the first sync after start fails because the network is not ready
- **THEN** the frame tries again after 60 seconds, not after the whole interval

#### Scenario: One source fails
- **WHEN** one of two sources cannot be reached
- **THEN** the other keeps syncing on its schedule

#### Scenario: Server asks to wait
- **WHEN** a server answers with HTTP 429 and `Retry-After`
- **THEN** the frame waits as long as asked, at least 15 minutes and at most 24 hours, also when the network changes
  meanwhile, before it tries that source again

### Requirement: Status
The API SHALL report for every source whether a sync is running or waits for the sync of another source, the time and the result of the last one, its error text, an error code from a fixed list, and the numbers of photos added, updated and removed. A request to sync a source that waits SHALL NOT start another.

#### Scenario: After a sync
- **WHEN** a sync of a source has finished
- **THEN** its status shows the time, `ok` and the three numbers, and no error code

#### Scenario: After a failure
- **WHEN** a sync of a source has failed
- **THEN** its status shows `ok` false, a readable error text and the error code of the failure

#### Scenario: Result from an older version
- **WHEN** the frame starts with a stored result of a failed sync that has no error code
- **THEN** its status shows the stored error text and no error code

#### Scenario: Waiting for another source
- **WHEN** a sync of a source is due while another source syncs
- **THEN** its status shows that it waits, not that it syncs, and its sync follows when the other one ends

### Requirement: Sync on request
The API SHALL start a sync of one source on request and answer at once. If one is already running for that source, the
request SHALL NOT start another and SHALL say so. A sync started on request SHALL check each file of that source
skipped as `unsupported` or `crashed` once more, even if its size and time are unchanged. A sync on the schedule, after
a change or after a network change SHALL NOT.

#### Scenario: Sync now
- **WHEN** a client asks for a sync of a source
- **THEN** the API answers 202 and the status of that source shows that a sync is running

#### Scenario: Clip checked again on request
- **WHEN** a video of a source is skipped as `unsupported` and the user chooses "Sync now" for that source
- **THEN** that sync downloads and checks the video once more, adds it if the frame can play it now, and otherwise
  keeps it on the list of skipped files

#### Scenario: Scheduled sync
- **WHEN** the same source syncs on its schedule afterwards, with the file unchanged
- **THEN** that sync does not download the video

### Requirement: Storage of the originals
Downloaded originals SHALL stay within the budget of their source. When it is exceeded, the originals of that source unused for the longest time SHALL be removed. A removed original SHALL be fetched again when a new rendering needs it, unless its source is in the state of rejected access. A download SHALL NOT leave less free storage than the storage reserve (`photo-library`), whatever the budgets are; one for a rendering someone waits for SHALL leave at least 100 MiB free.

#### Scenario: Budget exceeded
- **WHEN** the downloaded originals of a source exceed its budget
- **THEN** the ones of that source unused longest are removed, the photos stay in the index and in the slideshow

#### Scenario: Budgets larger than the storage
- **WHEN** the budgets of several sources together are more than the free storage
- **THEN** a download that would leave less free storage than the storage reserve fails with a readable error and nothing is removed from the library

#### Scenario: Removed original on a nearly full frame
- **WHEN** the free storage is below the storage reserve but more than 100 MiB plus the size of the original, and the slideshow waits for a photo whose original was removed from the cache
- **THEN** the original is downloaded and the photo is shown, while no original is downloaded for a photo that is only rendered ahead of time

#### Scenario: Storage almost full
- **WHEN** less than 100 MiB plus the size of the original would remain free and a rendering needs an original that was removed from the cache
- **THEN** the original is not downloaded, the rendering fails, the photo stays in the library, and the slideshow shows other photos

### Requirement: Remove a source
The user SHALL be able to remove a source. The frame SHALL then delete its stored credentials, ask the server to revoke them if the kind has any to revoke and the server has not already refused them, stop syncing it and remove its photos and downloaded originals. The removal SHALL answer without waiting for files to be deleted; files left by a removal that was cut off SHALL be deleted at the next start that can read the list of sources. Other sources and local photos SHALL be untouched.

#### Scenario: Remove
- **WHEN** the user removes a source
- **THEN** its credentials and photos are gone and the local photos and the other sources are untouched

#### Scenario: Source with many photos
- **WHEN** the user removes a source with 10,000 photos whose originals and rendered sizes are on the frame
- **THEN** the API answers without waiting for the files, the photos are gone from the library at once, and the files are deleted in the background

#### Scenario: App ends during the deletion
- **WHEN** the app ends while the files of a removed source are being deleted, and starts again with a readable list of sources
- **THEN** no original and no rendered size of that source is left after the start

### Requirement: Access to the sources
All endpoints for sources SHALL require a valid token. For its sources, the frame SHALL send requests only to the servers of its sources, while a login is being set up to the address given for it, and to revoke a leftover app password of version 0.1.0 to the server named with it. Requests for app updates are governed by `app-update`.

#### Scenario: Without token
- **WHEN** a client without a token lists the sources
- **THEN** the API answers 401

### Requirement: Existing connection after the update
A frame that has a Nextcloud account connected before this change SHALL keep it as a source after the update, with its settings, status, photos, photo IDs, hidden state and downloaded originals, without connecting again.

#### Scenario: Update
- **WHEN** a frame with a connected Nextcloud account and hidden photos is updated
- **THEN** the source is listed with its settings, the same photos are in the library with the same IDs and hidden state, and no new login is needed

### Requirement: Photos kept when the sources cannot be read
If the stored list of sources exists but cannot be read at start, the frame SHALL NOT remove the photos of remote sources, their comments, sections and hidden states, or their downloaded originals. No source syncs until the list can be read again or a source is set up anew.

#### Scenario: Damaged list of sources
- **WHEN** the frame starts and its stored list of sources is damaged
- **THEN** the photos from Nextcloud stay in the library with their comments, and none of them is removed

### Requirement: Rejected access
After a sync failed because the server refused the credentials for the folder, the share was withdrawn or the share
allows no reading, the frame SHALL try that source again automatically at most once a day, also across a restart; a
network change SHALL NOT shorten this. A new login, a change of the source's configuration or "Sync now" SHALL try at
once. Until a sync succeeds, the frame SHALL NOT fetch originals of that source for a rendering.

#### Scenario: Password changed on the server
- **WHEN** the app password of an account was revoked on the server and a sync fails with refused credentials
- **THEN** the frame makes no further attempt for that source before a day has passed, also after a restart of the
  app or a network change, and the status names the reason

#### Scenario: User logs in again
- **WHEN** the user logs in again to an account in this state, or chooses "Sync now", also right before a network
  change
- **THEN** the frame syncs that source at once

#### Scenario: One file refused
- **WHEN** the folder can be listed but the server refuses the download of one file
- **THEN** the sync fails as before and the frame tries again after 60 seconds, not after a day

#### Scenario: Removed original wanted
- **WHEN** a rendering needs an original of a source in this state that is no longer stored
- **THEN** the rendering fails without a request to the server, and the slideshow shows other photos

### Requirement: Bounded downloads
A download SHALL end when it delivers more bytes than the listing gave, or, without a listed size, than the server
announced or a fixed limit allows. It SHALL also end when it would leave less free storage than the reserve, when it
stays below a minimum speed or takes longer than a fixed time, or when its source is removed. A download that ends
this way SHALL leave no partial file and SHALL NOT hold up the sync of other sources for longer than that time.

#### Scenario: Server sends more than listed
- **WHEN** a server sends more bytes for a new file than its listing said
- **THEN** the download ends, no partial file stays, the file is reported as too large and not downloaded again while
  its size and time stay the same, and the sync goes on with the other files

#### Scenario: Known photo sends more than listed
- **WHEN** the original of a photo already in the library is fetched again and the server sends more bytes than listed
- **THEN** the download ends and the photo stays in the library with its hidden state, comment and section

#### Scenario: File replaced after the listing
- **WHEN** the server announces a size for a file that is clearly larger than the listing gave, because it was
  replaced in between
- **THEN** that file is skipped in this sync without failing it, and the next sync fetches the new version

#### Scenario: Download too slow
- **WHEN** a server delivers a file slower than the minimum speed, or so slowly that it would take longer than the
  fixed time
- **THEN** the download ends with an error that says so, and other sources sync on their schedule

#### Scenario: Source removed during a sync
- **WHEN** the user removes a source while its listing or one of its downloads runs
- **THEN** the listing or download ends, no partial file stays, the slideshow keeps running, and the next source can
  sync

### Requirement: Time limit of a sync
A sync of a source SHALL end after a fixed time, also while it lists the folder or downloads a file, with a readable
error that names the limit. What it downloaded before SHALL stay, no photo SHALL be removed, the other sources SHALL
sync afterwards, and the next sync of the source SHALL go on.

#### Scenario: Slow server with many folders
- **WHEN** a server answers every folder of a large tree so slowly that the sync would take longer than the limit
- **THEN** the sync ends at the limit with an error that says so, the photos downloaded so far stay, and the next
  source syncs

### Requirement: Rendering does not wait for downloads
An original of a remote photo that is not stored SHALL be fetched outside the rendering of other photos. While it
downloads, local photos and remote photos whose original is stored SHALL keep rendering.

#### Scenario: Slow server
- **WHEN** a rendering needs an original from a server that answers slowly
- **THEN** the renderings of local photos and of photos with a stored original finish meanwhile, and the slideshow
  keeps changing photos

#### Scenario: Two sizes of one photo
- **WHEN** two sizes of the same remote photo are wanted while its original is missing
- **THEN** the original is downloaded once and both renderings use it

### Requirement: Refetched original matches the index
When an original fetched for a rendering has, after its rotation, other dimensions than the photo in the library, or
the server announces it as clearly larger than listed, the frame SHALL discard it, the rendering SHALL fail, and the
source SHALL sync soon. An entity tag that differs on its own SHALL NOT discard an original whose dimensions match.

#### Scenario: Replaced on the server
- **WHEN** a photo was replaced on the server by an image of other dimensions or of a clearly larger size, and its
  original is fetched again for a rendering before the next sync
- **THEN** the image is discarded, nothing distorted is shown, and the source syncs within a minute

#### Scenario: Proxy changes the entity tag
- **WHEN** a proxy returns another entity tag for an unchanged file
- **THEN** the original is used for the rendering

### Requirement: Undecodable formats are not downloaded
When the first bytes of a file show a format the device cannot decode, such as HEIC before Android 9, the frame SHALL
end its download and remember the file with its size and time as not supported. The format SHALL be told by the
content, not by the file name. The frame SHALL fetch such a file once more after the app has changed its version
(`photo-library` › Skipped files after an update) and at a sync on request.

#### Scenario: HEIC on Android 6
- **WHEN** a source on a frame with Android 6 lists HEIC photos
- **THEN** each is ended after its first bytes, it is reported as not supported, and it is not downloaded again while
  its size and time stay the same, the app keeps its version and no sync is requested

#### Scenario: JPEG with a HEIC name
- **WHEN** a file named `.heic` holds a JPEG
- **THEN** it is downloaded and shown

#### Scenario: HEIC after an update
- **WHEN** the frame of the scenario "HEIC on Android 6" is updated to another version
- **THEN** the next sync fetches the first bytes of each of these files once more, and they stay reported as not
  supported

### Requirement: Widening the folder of an account
For a source whose kind needs a choice of folder (an account), a change SHALL count as widening when it sets the first folder, switches subfolders on, sets a folder that is neither the old one nor below it, or sets a folder below the old one while subfolders were off. Folders SHALL be compared by path segment and with exact case. Every other change, and every change of a share-link source, SHALL NOT count as widening.

#### Scenario: Whole account
- **WHEN** a client changes the folder of an account from `/Photos` to `/`
- **THEN** the change counts as widening

#### Scenario: Deeper folder with subfolders on
- **WHEN** the folder of an account is `/Photos` with subfolders on and a client sets `/Photos/2024`
- **THEN** the change does not count as widening

#### Scenario: Deeper folder with subfolders off
- **WHEN** the folder of an account is `/Photos` with subfolders off and a client sets `/Photos/Private`
- **THEN** the change counts as widening

#### Scenario: Other case
- **WHEN** the folder of an account is `/Photos` and a client sets `/photos`
- **THEN** the change counts as widening

#### Scenario: Share link
- **WHEN** a client changes the folder of a share-link source to `/`
- **THEN** the change does not count as widening

### Requirement: Proof for widening an account folder
A widening change SHALL succeed only if the device that sends it completed a login for exactly this account within the last 30 minutes: one that added the source, renewed its credentials or confirmed it. Otherwise the frame SHALL refuse the whole change with 403 `account_login_required` naming the widening fields, after checking the fields. The proof SHALL live in memory only.

#### Scenario: Visitor widens to the whole account
- **WHEN** a device that never logged in to the account sets the folder of an account source to `/`
- **THEN** the API answers 403 with `account_login_required`, the source keeps its folder, and no sync of `/` starts

#### Scenario: After a confirmation login
- **WHEN** a device confirms the account by a login and sets the folder to `/` 10 minutes later
- **THEN** the change is applied and the next sync reads the whole account

#### Scenario: Proof expired
- **WHEN** a device completed a login for the account 31 minutes ago and now widens its folder
- **THEN** the API answers 403 with `account_login_required`

#### Scenario: Proof of another device
- **WHEN** a laptop confirmed the account and a phone widens the folder within the 30 minutes
- **THEN** the API answers 403 with `account_login_required` to the phone

#### Scenario: First folder after connecting
- **WHEN** a device connects a new account by the login flow and chooses its first folder
- **THEN** the folder is stored without a further login

#### Scenario: Invalid value and widening together
- **WHEN** a client sets an invalid interval and a wider folder in one change without a proof
- **THEN** the API answers 400 naming the interval, and nothing changes

#### Scenario: Narrowing and other settings
- **WHEN** a device without a proof narrows the folder of an account, renames it or changes its interval
- **THEN** the change is applied

### Requirement: Source names on one line
When a source is added or renamed, control characters in its name, line breaks included, SHALL become a space before the name is trimmed and its length is checked, as for the frame name and device names. A name that is empty afterwards SHALL be refused naming the field, as an empty name is today.

#### Scenario: Name with a line break
- **WHEN** a client renames a source to "Summer" followed by a line break and "2026"
- **THEN** the source is named "Summer 2026"

#### Scenario: Only control characters
- **WHEN** a client renames a source to a name that consists only of control characters
- **THEN** the API answers 400 naming the field `name`, and the source keeps its name

### Requirement: Videos from sources
A sync SHALL download a video whole before it can be shown. A video whose listed size is larger than 1 GiB SHALL be
remembered as `too_large` without a download. A downloaded video the device cannot play SHALL be remembered with its
size and time as not supported and SHALL NOT be downloaded again while they stay the same.

#### Scenario: Clip on a share
- **WHEN** an MP4 video the device can play is added to the folder of a source and a sync runs
- **THEN** it is downloaded, enters the index as a video and joins the slideshow

#### Scenario: Large video on a share
- **WHEN** the folder of a source lists a video of 2 GiB
- **THEN** it is reported as too large and nothing of it is downloaded

#### Scenario: HEVC on an old frame
- **WHEN** a source lists a HEVC video that the frame cannot play
- **THEN** it is downloaded once, reported as not supported, and not downloaded again while its size and time stay the
  same

### Requirement: Original of a video before it is shown
A video of a source SHALL be shown only while its original is on the device. When the original of an upcoming video
has been removed to keep the storage budget, the frame SHALL fetch it again as part of rendering ahead, and SHALL show
the items after it until it is there.

#### Scenario: Original removed by the budget
- **WHEN** the next item is a video of a source whose original was removed to keep the source's storage budget
- **THEN** the frame shows the item after it and downloads the video's original, and the video is played when it comes
  up again in the order after the download

### Requirement: Originals survive a power cut
The frame SHALL write an original to the storage completely before it takes it as present. An original of 0 bytes
SHALL count as missing, so that it is fetched again when it is needed.

#### Scenario: Power cut after a download
- **WHEN** the power fails shortly after the original of a remote photo was downloaded
- **THEN** after the start the original is either complete or missing, and a missing one is fetched again when the
  photo is rendered

#### Scenario: Original of 0 bytes
- **WHEN** the stored original of a remote photo has 0 bytes
- **THEN** a rendering of the photo fetches it again instead of failing on it, and a sync with an unchanged entity
  tag fetches it again while the budget has room

### Requirement: Quarantine kept by a sync
A sync that fetches the original of a photo whose file did not change SHALL leave its quarantine as it is in the
library when the result is applied.

#### Scenario: Crash during the sync
- **WHEN** a sync fetches the original of an unchanged photo again and the decoder crashes on that photo while the
  sync runs
- **THEN** the photo is still quarantined after the sync

#### Scenario: Retry during the sync
- **WHEN** a sync fetches the original of an unchanged quarantined photo again and a paired client retries the photo
  while the sync runs
- **THEN** the photo is not quarantined after the sync

### Requirement: A download holds up only its own photo
A download of an original SHALL hold up no rendering of another photo. Two downloads of the same original SHALL NOT
run at once.

#### Scenario: Long download
- **WHEN** a sync downloads a large original slowly and a rendering needs the original of another photo of the source
- **THEN** that rendering fetches its original without waiting for the slow download

#### Scenario: Same photo
- **WHEN** a sync and a rendering need the same original at once
- **THEN** it is downloaded once

### Requirement: Spaces in folder names
The frame SHALL keep spaces at the start and the end of a folder name inside the path of a source. It SHALL remove spaces around the whole input; a last name that ends with a space can be given with a `/` after it.

#### Scenario: Folder name with a space at its end
- **WHEN** a client sets the folder `/Trips /2026`
- **THEN** the source syncs the folder `2026` inside the folder `Trips ` with its space

#### Scenario: Space around the input
- **WHEN** a client sets the folder ` /Photos `
- **THEN** the source's folder is `/Photos`

#### Scenario: Last name ends with a space
- **WHEN** a client sets the folder `/Trips /`
- **THEN** the source syncs the folder `Trips ` with its space
