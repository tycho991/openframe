# web-admin Specification

## Purpose
Provides a modern admin interface in the browser of a laptop or phone. It lets users maintain a frame's photos, albums and settings without having to operate anything on the frame itself.

## Requirements

### Requirement: Served by the frame
The admin interface SHALL be served by the frame at `/` and work without internet access. It SHALL NOT load resources from foreign servers.

#### Scenario: Offline on the home network
- **WHEN** the home network has no internet access and the user opens the frame's address
- **THEN** the admin interface loads completely

### Requirement: Supported browsers
The admin interface SHALL work in the two most recent major versions each of Firefox, Chrome and Safari on desktop and mobile devices. It SHALL be usable from 360 px width without horizontal scrolling, in portrait and in landscape.

#### Scenario: Phone
- **WHEN** the user opens the interface on a phone with 390 px width
- **THEN** all functions are reachable without horizontal scrolling

#### Scenario: Phone in landscape
- **WHEN** the user turns a phone with 390 × 844 px to landscape
- **THEN** all functions are reachable without horizontal scrolling and the navigation does not cover the content

### Requirement: Pairing in the interface
Without a valid token the interface SHALL show the pairing dialog, unless it was opened through a pairing link. After successful pairing it SHALL store the token in the browser. On a 401 response it SHALL return to the pairing dialog. While pairing by code is locked, the dialog SHALL show the waiting time the frame reports in its answer, in minutes and seconds.

#### Scenario: First visit
- **WHEN** a browser opens the interface for the first time without a pairing link
- **THEN** the user sees the pairing dialog with the hint to scan the QR code on the frame or to enter the code below it

#### Scenario: Returning visit
- **WHEN** a paired browser opens the interface again
- **THEN** the user sees their photos directly

#### Scenario: Locked for longer
- **WHEN** the frame refuses a code because pairing by code is locked and reports a waiting time of 1,200 seconds
- **THEN** the dialog shows a waiting time of 20:00, whatever the text of the frame's message

### Requirement: Skipped files
If the photo folder contains files that the frame could not accept, the interface SHALL point this out and list them with path and reason. The reasons `crashed` and `too_large` SHALL have their own texts.

#### Scenario: HEIC over USB on an old device
- **WHEN** a HEIC file has been copied into the photo folder over USB on a frame with Android 6
- **THEN** the interface shows a hint, and the list names the file with the reason "not supported"

#### Scenario: File that crashed the decoder
- **WHEN** a file was skipped because the decoder crashed on it
- **THEN** the list names it with a reason saying that it made the decoder crash

### Requirement: Edit photos
In the interface it SHALL be possible to hide, unhide and delete individual or several selected photos. Deleting SHALL be confirmed beforehand, saying that the photos go to the trash for 7 days, where every paired device can see and restore them. A detail view SHALL show the photo larger, as the frame shows it (section, fill mode and black borders in the screen's aspect ratio), with album, capture date and dimensions.

#### Scenario: Hide several
- **WHEN** the user selects three photos and chooses "Hide"
- **THEN** all three are marked as hidden and no longer appear in the slideshow

#### Scenario: Confirm delete
- **WHEN** the user chooses "Delete"
- **THEN** the interface asks for confirmation, saying that the photos stay in the trash for 7 days and that every paired device can see them there, and moves them only afterwards

#### Scenario: Detail view of a portrait photo
- **WHEN** the user opens a portrait photo without a section on a landscape frame in the fill mode `auto`
- **THEN** the detail view shows it in the frame's aspect ratio with the same black borders and the same part as the frame

### Requirement: Choose a section
From the detail view the user SHALL be able to choose a photo's section in an editor. It SHALL show the photo in a viewport of the frame's aspect ratio as the frame would show it, move it by dragging and with the arrow keys and zoom it with two fingers, the mouse wheel, buttons and keys, within the zoom range of the frame. "Automatic" SHALL remove the section. Nothing SHALL be stored before "Save".

#### Scenario: Move the section
- **WHEN** the user drags a portrait photo down in the editor of a landscape frame and saves
- **THEN** the frame shows the upper part of the photo at once if it is on screen, otherwise when it appears next, and the detail view shows the same part

#### Scenario: Zoom out to borders
- **WHEN** the user zooms out until the whole photo is visible and saves
- **THEN** the editor and the frame show the whole photo with black borders, and the editor does not zoom out further

#### Scenario: Back to automatic
- **WHEN** the user chooses "Automatic" for a photo with a section and saves
- **THEN** the photo has no section, and the fill mode applies to it again

#### Scenario: Cancel
- **WHEN** the user moves the photo in the editor and closes it without saving
- **THEN** the photo's section is unchanged

#### Scenario: Move with the keyboard
- **WHEN** the user moves the focus to the editor's viewport with the Tab key, presses the up arrow key several times and saves, using no pointer
- **THEN** the shown part moves with each key press, and the frame and the detail view show the part the editor showed

### Requirement: Section editor on the phone
The section editor SHALL be usable on a phone from 360 px width: its viewport SHALL fit the width without horizontal scrolling, and its buttons SHALL be at least 44 px high and wide.

#### Scenario: Phone in portrait
- **WHEN** the user opens the editor of a landscape frame on a phone with 390 px width
- **THEN** the viewport takes the width of the screen, the photo can be moved with one finger and zoomed with two, and all buttons are reachable without scrolling sideways

### Requirement: Upload in the interface
It SHALL be possible to upload photos and videos by file selection and by drag and drop, optionally into an existing album at any depth or into a new album, also below an existing one. Progress SHALL be visible per file. Errors SHALL be reported per file without aborting the other uploads. With "New album" chosen, the upload SHALL NOT start before the new album has a name, and the name field SHALL say so.

#### Scenario: Partial failure
- **WHEN** the user uploads five files, one of which is a text file
- **THEN** four are uploaded and an error message appears for the text file

#### Scenario: New sub-album
- **WHEN** the user uploads a photo into a new album `2025` below `family`
- **THEN** the photo appears in the album `family/2025`

#### Scenario: New album without a name
- **WHEN** the user chooses "New album", adds a photo and leaves the name empty
- **THEN** "Start upload" is disabled, the name field says that a name is needed, and nothing is uploaded

#### Scenario: Video the frame cannot play
- **WHEN** the user uploads a photo and a video that the frame cannot play
- **THEN** the photo is uploaded, and the video's row says that the frame cannot play this video

### Requirement: Albums
The interface SHALL have no separate albums section. Each album heading in the photo overview SHALL have a switch that hides and unhides the album with its sub-albums and shows whether its photos are visible. A sub-album whose state differs from its parent SHALL be marked as an exception. The heading for photos without an album SHALL have no switch.

#### Scenario: Hide album
- **WHEN** the user turns off the switch on the heading of the album `holiday`
- **THEN** the slideshow shows no more photos from `holiday` and its sub-albums, and their switches show them as hidden

#### Scenario: Show a sub-album of a hidden album
- **WHEN** `holiday` is hidden and the user turns on the switch of `holiday/2024`
- **THEN** the slideshow shows the photos of `holiday/2024`, and the album is marked as an exception

#### Scenario: Switching a parent removes exceptions
- **WHEN** `holiday/2024` is an exception and the user switches `holiday`
- **THEN** `holiday/2024` follows `holiday` and is no longer marked as an exception

#### Scenario: Old bookmark
- **WHEN** the user opens a bookmark to the former albums section
- **THEN** the interface shows the photo overview and the address bar shows the address of the photo overview

### Requirement: Edit settings
The interface SHALL be able to edit all settings that the API offers and SHALL show validation errors at the affected field. Saved changes SHALL be confirmed without reloading. Settings loaded from the frame SHALL NOT overwrite input the user has not saved. A saved frame name SHALL appear in the header without reloading.

#### Scenario: Error at the field
- **WHEN** the user saves an invalid interval
- **THEN** the error message appears at the interval field and nothing is saved

#### Scenario: Settings change elsewhere while typing
- **WHEN** the user has typed a new interval without saving and the settings change on another device
- **THEN** the interval field keeps the typed value

#### Scenario: Rename the frame
- **WHEN** the user changes the frame name to "Holiday frame" and saves
- **THEN** the header shows "Holiday frame" without reloading

### Requirement: Paired devices
The interface SHALL list the paired devices and allow revoking a pairing and renaming a device. The current device SHALL be recognizable in the list. For each device the list SHALL show how it paired: with the code, with the QR code, by an invitation of a named device or of a removed device, or that this is unknown.

#### Scenario: Remove old device
- **WHEN** the user chooses "Revoke pairing" for another device
- **THEN** it disappears from the list and the current device stays paired

#### Scenario: Rename device
- **WHEN** the user chooses "Rename" for the current device and saves a new name
- **THEN** the list shows the new name without reloading

#### Scenario: Invited device
- **WHEN** a device was paired by an invitation from the phone "Anna's phone"
- **THEN** the list shows that "Anna's phone" invited it, and after a rename of the phone its new name

#### Scenario: Inviting device removed
- **WHEN** the device that invited another one has been revoked
- **THEN** the list shows that a removed device invited it

#### Scenario: Pairing from before the update
- **WHEN** a device paired before the frame recorded the origin
- **THEN** the list shows that its origin is unknown

### Requirement: Language
The interface SHALL support German and English and take the language from the browser as long as the user does not choose another. The choice applies per browser and is independent of the language on the frame. Numbers SHALL be written with the digit grouping and decimal separator of the interface language.

#### Scenario: German browser
- **WHEN** the browser reports German as its preferred language
- **THEN** the interface appears in German

#### Scenario: German numbers
- **WHEN** the interface is in German, the library holds 10,234 photos, a photo has 3.4 MB and the user saves an interval of 1 second
- **THEN** the count reads "10.234 Fotos", the detail view "3,4 MB" and the error at the field "Erlaubt: 5 bis 86.400"

### Requirement: Current state
The interface SHALL show changes made elsewhere, for example over USB or from a second browser, after 30 seconds at the latest, without the user reloading.

#### Scenario: Photo over USB
- **WHEN** the interface is open and a photo arrives over USB
- **THEN** it appears in the grid after 30 seconds at the latest

### Requirement: Pairing from a pairing link
The interface SHALL redeem a pairing link on its own, after removing the secret from the address bar and the history. If the browser already has a valid token, it SHALL discard the secret without redeeming it. After pairing it SHALL show once under which name the device was paired, with the option to rename it.

#### Scenario: Opened through a pairing link
- **WHEN** a browser without a token opens the interface through a valid pairing link
- **THEN** the user sees their photos and the name under which the device was paired, and the address bar no longer contains the secret

#### Scenario: Expired pairing link
- **WHEN** a browser without a token opens an expired pairing link
- **THEN** the interface shows the pairing dialog with the hint to scan the QR code again

#### Scenario: Already paired
- **WHEN** a paired browser opens a valid pairing link
- **THEN** the list of paired devices stays unchanged and the link stays valid

### Requirement: Invite a device
The interface SHALL be able to create an invitation from the list of paired devices. It SHALL show the invitation as a QR code and as a selectable link, together with the remaining validity, and SHALL say that the invited device gets the same rights as every paired device, including deleting photos, changing sources and settings and revoking other devices. After expiry it SHALL offer to create a new invitation.

#### Scenario: Show invitation
- **WHEN** the user chooses "Invite device" in the list of paired devices
- **THEN** the interface shows a QR code, the link, the remaining time and the note on the invited device's rights

#### Scenario: Invitation accepted
- **WHEN** another device redeems the invitation shown
- **THEN** it appears in the list of paired devices after 30 seconds at the latest

### Requirement: Sources in the interface
The interface SHALL have a section for sources: list them with name, kind and status, add one by the Nextcloud login flow or by a share link (with an optional password), and for each edit name, folder, subfolders, interval, removal of vanished photos and the storage budget, start a sync, show the status of the last sync with its error in readable form, and remove it after a confirmation. Validation errors SHALL appear at the affected field.

#### Scenario: Add a share link
- **WHEN** the user pastes the link of a share and chooses "Add"
- **THEN** the source appears in the list and shows that its first sync is running

#### Scenario: Share needs a password
- **WHEN** the share is protected and no password was given
- **THEN** the interface asks for the password at the password field

#### Scenario: Connect
- **WHEN** the user gives a server address and chooses "Connect"
- **THEN** the interface opens the approval page of Nextcloud in a new tab and shows that it waits for the approval

#### Scenario: Connected
- **WHEN** the approval has been given
- **THEN** the interface lists the account with its user name and shows its settings

#### Scenario: Several sources
- **WHEN** two sources exist
- **THEN** the list shows both with their own status, and syncing or removing one leaves the other as it is

#### Scenario: Sync now
- **WHEN** the user chooses "Sync now" for a source
- **THEN** the interface shows that a sync is running and then its result with the three numbers

#### Scenario: Error of the last sync
- **WHEN** the last sync of a source failed
- **THEN** the interface shows the time and a readable error, and no password and no share link token

#### Scenario: Disconnect
- **WHEN** the user removes a source and confirms
- **THEN** the source leaves the list and its photos disappear from the overview

### Requirement: Photos from Nextcloud in the overview
The photo overview SHALL show photos from Nextcloud like local ones, with albums and hiding. For them the interface SHALL NOT offer deleting, but point to hiding. This SHALL also hold for a selected photo whose album heading has been folded since it was selected.

#### Scenario: Select Nextcloud photos
- **WHEN** the user selects a Nextcloud photo
- **THEN** hiding is offered and deleting is not

#### Scenario: Selection in a folded album
- **WHEN** the user selects a Nextcloud photo and a local photo in two open albums and then folds the album of the Nextcloud photo
- **THEN** both photos stay selected, hiding is offered and deleting is not

### Requirement: Note on instant changes
If the frame changes photos instantly because its display could not keep up with a transition, the interface SHALL say so next to the setting for the transition and SHALL say that changing the transition or its duration tries it again.

#### Scenario: Frame with a weak GPU
- **WHEN** the frame has fallen back to instant changes and the settings are open
- **THEN** a note next to the transition names this and how to try again

#### Scenario: Frame that manages the transition
- **WHEN** the frame shows its transitions
- **THEN** no such note appears

#### Scenario: After saving another transition
- **WHEN** the note is shown, the user changes the transition or its duration and saves
- **THEN** the note is gone after saving and does not come back with the state read right after it

### Requirement: Display schedule in the interface
The settings SHALL show the display schedule with its on/off switch, the week grid (see Week grid of the schedule), the minutes after waking, the dim mode, the dim level, and for mode `sun` the frame's place. In mode `fixed` the grid SHALL show each day's dim time and let the user set it; in mode `sun` it SHALL hide the dim times. Changes in the grid SHALL be saved with the other settings.

#### Scenario: Set the schedule
- **WHEN** the user switches the schedule on, moves Saturday's block to start at 09:00 and saves
- **THEN** the change is confirmed without reloading and the frame follows the new times

#### Scenario: Dim in the evening
- **WHEN** the user sets Wednesday's dim time to 20:30 and the dim level to 25 % and saves
- **THEN** the change is confirmed without reloading, and an invalid dim time shows its error at Wednesday

#### Scenario: Dim by the sun
- **WHEN** the user chooses the dim mode "By the sun", picks a place and saves
- **THEN** the change is confirmed without reloading, the grid shows no dim times, and today's sunrise and sunset at that place are shown

### Requirement: Schedule notices in the interface
While device administration is not active, the schedule's switch SHALL be disabled, with a notice that it can be activated in the device menu on the frame. While the brightness cannot be changed, the dim fields SHALL carry the brightness notice.

#### Scenario: No device administration
- **WHEN** the user opens the settings of a frame on which device administration is not active
- **THEN** the schedule's switch is disabled and the notice explains the entry in the device menu

### Requirement: Display state and manual switch
The interface SHALL show whether the display is on, why, and when it changes next by itself, and SHALL offer a button to switch it off or on now. The button SHALL be disabled while device administration is not active. It SHALL also show the current brightness, whether the schedule dims, and a slider that sets the brightness at once, disabled while the brightness cannot be changed. The state SHALL follow changes made elsewhere as in "Current state".

#### Scenario: Switch off now
- **WHEN** the display is on by day and the user chooses "Turn display off"
- **THEN** the display goes off, and the interface shows it as off until the next switching time

#### Scenario: Changed on the frame
- **WHEN** the interface is open and someone wakes the frame with the power button at night
- **THEN** the interface shows the display as on after 30 seconds at the latest

#### Scenario: Brightness now
- **WHEN** the user drags the brightness slider to 60 % and lets go
- **THEN** the frame's display is at 60 % at once and the interface shows 60 %

### Requirement: Edit the comment
The detail view of a photo SHALL show its comment and SHALL let the user write, change and remove it, for local and remote photos alike. It SHALL show how many of the 500 characters are used. A rejected comment SHALL show its error at the field and keep the text the user wrote.

#### Scenario: Write a comment
- **WHEN** the user writes "Grandma's 80th birthday" into the comment field of a photo and saves
- **THEN** the detail view shows the saved comment without reloading, and the frame shows it in the caption

#### Scenario: Remove a comment
- **WHEN** the user empties the comment field and saves
- **THEN** the photo has no comment

#### Scenario: Nextcloud photo
- **WHEN** the user opens the detail view of a photo from Nextcloud
- **THEN** the comment field can be edited

#### Scenario: Text too long
- **WHEN** the user tries to save a comment of more than 500 characters
- **THEN** the error appears at the comment field, nothing is saved and the text stays in the field

### Requirement: Location in the detail view
The detail view SHALL show a photo's place name as the frame names it, in the frame's language, and its coordinates as numbers. It SHALL show no map and SHALL NOT load anything from another server for it. A photo without a position SHALL show no location.

#### Scenario: Photo with position
- **WHEN** the user opens the detail view of a photo taken in Siena on a frame set to German, in an interface in English
- **THEN** it shows "Siena, Italien" and the coordinates 43.3188, 11.3308

#### Scenario: Photo without position
- **WHEN** the user opens the detail view of a photo without GPS data
- **THEN** no location is shown

### Requirement: Attribution of the place data
The interface SHALL name GeoNames as the source of the place names with its licence (CC BY 4.0), next to each place setting (the place in the captions and the frame's place in the display schedule), with a link to the licence text and a note on the changes made to the data: converted, positions rounded, one German name chosen per place. The attribution SHALL be available offline, and the full source note SHALL be reachable offline from the licence menu.

#### Scenario: Settings open
- **WHEN** the user opens the caption settings without internet access
- **THEN** the attribution of GeoNames and its licence is shown next to the place setting

#### Scenario: Licence and changes
- **WHEN** the user opens the caption settings
- **THEN** the licence name links to the text of CC BY 4.0 and the attribution says how the data was changed
- **AND** the licence menu opens the full source note of the place data without internet access

#### Scenario: Frame's place
- **WHEN** the user opens the display schedule in mode "By the sun"
- **THEN** the attribution of GeoNames and its licence is shown next to the frame's place

### Requirement: Navigation by width
Below 600 px width the interface SHALL show its sections in a navigation bar at the bottom, each with icon and
label. From 600 px it SHALL show them in a navigation rail at the left edge, and from 1200 px in a side navigation
with labels. The current section SHALL be marked in every form.

#### Scenario: Phone
- **WHEN** the interface is open at 390 px width
- **THEN** the sections are in a bar at the bottom and the current one is marked

#### Scenario: Tablet in portrait
- **WHEN** the interface is open at 800 px width
- **THEN** the sections are in a rail at the left edge

#### Scenario: Desktop
- **WHEN** the interface is open at 1280 px width
- **THEN** the sections are in a side navigation with their labels

### Requirement: Detail views by width
The photo detail SHALL open as a full-screen layer below 600 px width, as a sheet over the list from 600 px and as
a panel next to the list from 1200 px, where the list stays usable and choosing another photo shows it in the
panel. Closing the detail SHALL return to the same place in the list.

#### Scenario: Detail as a panel
- **WHEN** the user opens a photo at 1280 px width and then chooses another photo in the grid
- **THEN** the panel shows the second photo and the grid stays visible next to it

#### Scenario: Detail on a phone
- **WHEN** the user opens a photo at 390 px width and closes it again
- **THEN** the detail covers the screen while open, and afterwards the grid shows the same photos as before

### Requirement: Layout follows width and orientation
When the width class changes, for example because a tablet is rotated or a window is resized, the interface SHALL
switch its layout without reloading. It SHALL keep the open section, an open detail, the scroll position and
input that has not been saved.

#### Scenario: Rotate a tablet
- **WHEN** the photo detail is open at 1280 × 800 px and the tablet is rotated to 800 × 1280 px
- **THEN** the same photo is shown as a sheet, and closing it shows the grid at the same place

#### Scenario: Unsaved input
- **WHEN** the user has changed the frame's name in the settings without saving and the width class changes
- **THEN** the changed name is still in the field

### Requirement: Touch targets
Every control of the interface SHALL offer a touch target of at least 44 × 44 px, also where the visible control
is smaller.

#### Scenario: Controls on a phone
- **WHEN** the interface is open at 360 px width in any section
- **THEN** no button, link, switch or tile has a touch target smaller than 44 × 44 px

### Requirement: Keyboard operation
Every function of the interface SHALL be reachable with the keyboard. The focus SHALL always be visible, and when a
layer, sheet, panel or dialog closes, the focus SHALL return to the control that opened it. A dialog that opened without such a control, as the upload dialog after a drop, SHALL return the focus to the control that otherwise opens it.

#### Scenario: Close the photo detail
- **WHEN** the user opens a photo with the keyboard and closes the detail with Escape
- **THEN** the focus is on the tile of that photo

#### Scenario: Close the upload dialog
- **WHEN** the user drops files on the photo list and closes the upload dialog with Escape or its button
- **THEN** the focus is on "Upload"

#### Scenario: Close the section editor
- **WHEN** the user opens the section editor from the detail view and saves or cancels
- **THEN** the focus is on the control that opened the editor

### Requirement: Safe areas
On devices whose screen has a notch, rounded corners or a home indicator, navigation and content SHALL stay inside
the safe area of the screen.

#### Scenario: Phone with a home indicator
- **WHEN** the interface is open on a phone with a home indicator
- **THEN** the labels of the bottom navigation bar are above the home indicator

### Requirement: Theme choice
The interface SHALL follow the system's light or dark colour scheme unless the user chooses light or dark. The
choice SHALL be offered next to the language in one place reachable from every section, apply per browser and be
kept after reloading.

#### Scenario: System in dark mode
- **WHEN** the system uses the dark colour scheme and the user has not chosen a theme
- **THEN** the interface appears in the dark theme

#### Scenario: Choice is kept
- **WHEN** the user chooses the light theme and reloads the page
- **THEN** the interface appears in the light theme, also while the system uses the dark scheme

### Requirement: Quarantined photos in the interface
For a quarantined photo, the photo grid and the detail view SHALL show a placeholder without requesting the image. The section editor SHALL NOT be offered for it. Selecting, deleting and hiding SHALL stay possible as for other photos, and the detail view SHALL offer to try the photo again.

#### Scenario: Grid with a quarantined photo
- **WHEN** the overview shows a quarantined photo
- **THEN** its tile shows the placeholder and the browser requests no image for it

#### Scenario: Album with only quarantined photos
- **WHEN** every photo of an album is quarantined and the user opens its heading
- **THEN** the album's grid shows only placeholders and the browser requests no image for them

#### Scenario: Try again
- **WHEN** the user chooses to try a quarantined photo again in the detail view
- **THEN** the photo is no longer quarantined and its image is requested again

### Requirement: Safe mode notice
While the frame is in safe mode, the interface SHALL show a banner that explains that photos are paused after repeated crashes and offers to start the frame normally. The error codes `safe_mode`, `storage_unavailable`, `decoder_unavailable` and `image_too_large` SHALL each have an understandable message.

#### Scenario: Frame in safe mode
- **WHEN** the user opens the interface of a frame in safe mode
- **THEN** a banner explains the safe mode and offers "Start normally"

#### Scenario: Start normally from the banner
- **WHEN** the user chooses "Start normally" in the banner
- **THEN** the frame restarts in normal mode and the banner disappears once the frame reports normal mode

#### Scenario: Upload of an oversized image
- **WHEN** the user uploads an image over the size limit
- **THEN** the interface names the file and says that the image is too large

### Requirement: Software update in the interface
The settings SHALL have a section "Software" that shows the installed version, the latest version found with its release notes, the state of check, download and installation, the last check and the last error. It SHALL offer "Check now" and, while an update is ready, "Install on the frame". The switch for automatic checks SHALL name GitHub. The section SHALL follow changes as in "Current state".

#### Scenario: Update ready
- **WHEN** 0.4.0 is ready on a frame running 0.3.0 and the user opens the settings
- **THEN** the section shows 0.3.0, 0.4.0 with its notes and the button "Install on the frame"

#### Scenario: Check now
- **WHEN** the user chooses "Check now"
- **THEN** the section shows that the check runs and then its result, without reloading

#### Scenario: Own build
- **WHEN** the frame runs a build that is not signed with the official certificate
- **THEN** the section says that updates exist only for official builds and offers no check

### Requirement: Release notes as plain text
The interface SHALL show release notes as plain text, never as HTML or rendered Markdown, so that no markup or link in them takes effect.

#### Scenario: Markup in the notes
- **WHEN** the notes of a release contain `<img src=x onerror=alert(1)>` and a `javascript:` link
- **THEN** both appear as text, and nothing runs

### Requirement: Installing explained in the interface
"Install on the frame" SHALL say that the confirmation happens on the frame. While Android does not allow openframe to install apps, the button SHALL be disabled, with a notice that installing apps from unknown sources has to be allowed on the frame.

#### Scenario: Request sent
- **WHEN** the user chooses "Install on the frame"
- **THEN** the interface says that the dialog is now open on the frame and has to be confirmed there

#### Scenario: Installing not allowed
- **WHEN** an update is ready on a frame that does not allow installing apps
- **THEN** the button is disabled and the notice names the setting on the frame

### Requirement: Reload after a frame update
When the installed version the frame reports differs from the version the interface was built with, the interface SHALL reload itself if no input is unsaved, and otherwise SHALL show a notice to reload. While an installation runs, a frame that does not answer SHALL count as restarting, not as an error.

#### Scenario: After the installation
- **WHEN** the user chose "Install on the frame", someone confirmed the dialog, and the server answers again
- **THEN** within 30 seconds the interface reloads and shows the new installed version

#### Scenario: Unsaved input
- **WHEN** the frame updated itself while the user is typing a comment
- **THEN** the interface keeps the input and shows a notice to reload

### Requirement: Unknown values from the frame
A phase, error code or refusal code from the frame that the interface does not know SHALL be shown as its raw value, without breaking the view.

#### Scenario: Newer frame, older interface
- **WHEN** the frame reports an error code the interface has no text for
- **THEN** the section shows the code itself and stays usable

### Requirement: Brightness in the settings
The settings SHALL show the brightness with its mode (Android's setting, a fixed level, automatic) and the level. Automatic SHALL be offered only where the frame supports it. While the brightness cannot be changed, only Android's setting SHALL be selectable, with a notice that the permission can be granted in the device menu on the frame.

#### Scenario: Fixed level
- **WHEN** the user chooses a fixed level of 40 % and saves
- **THEN** the change is confirmed without reloading and the frame's display is at 40 %

#### Scenario: No permission
- **WHEN** the user opens the settings of a frame that may not modify system settings
- **THEN** only Android's setting can be chosen and the notice explains the entry in the device menu

#### Scenario: No light sensor
- **WHEN** the user opens the settings of a frame without a light sensor
- **THEN** automatic brightness is not offered

### Requirement: Warning for an enlarged section
While the part shown in the section editor has fewer original pixels than the frame's screen, so that the frame would enlarge it, the editor SHALL show a warning that names the share of the screen's resolution the part has. The warning SHALL disappear as soon as the part is sharp again, and it SHALL NOT prevent saving.

#### Scenario: Zoom into a phone photo
- **WHEN** the user zooms a photo of 1600×1200 pixels to zoom 2 in the editor of a frame with a screen of 1920×1200 and saves
- **THEN** the editor showed a warning that the part has about 42 % of the screen's resolution, and the frame shows the photo with zoom 2

#### Scenario: Sharp again
- **WHEN** the editor shows the warning and the user zooms out until the part has at least as many original pixels as the screen
- **THEN** the warning disappears

#### Scenario: Small photo without a section
- **WHEN** the user opens the editor for a photo of 1280×960 pixels without a section in the fill mode `fill` on a frame with a screen of 1920×1200
- **THEN** the editor shows the warning with about 67 %, because the frame already enlarges this photo

### Requirement: Zoom buttons stop at the sharp limit
The editor's zoom buttons and its zoom keys SHALL stop at the largest zoom at which the part is still sharp before they zoom past it, in both directions. Two fingers and the mouse wheel SHALL zoom across this limit without stopping.

#### Scenario: Stop before enlarging
- **WHEN** a photo of 4000×3000 pixels is at zoom 1.8 in the editor of a frame with a screen of 1920×1200 and the user presses the zoom-in button
- **THEN** the zoom becomes about 2.08, one original pixel per screen pixel, without a warning, and the next press zooms further and shows the warning

#### Scenario: Stop with the plus key
- **WHEN** the same photo is at zoom 1.8 and the user presses `+` in the focused viewport
- **THEN** the zoom becomes about 2.08 without a warning, as with the button

### Requirement: Source errors in the interface language
The interface SHALL show the error of a source's last sync and the error of a failed account login by their error
code, in the language of the interface, with the frame's English text at most as a detail. A result without an error
code SHALL show its text as before, and an unknown code SHALL be shown as it is.

#### Scenario: Sync failed in German
- **WHEN** the interface is in German and the last sync of a source failed because the server was not reachable
- **THEN** the source card shows the German text for that error and the time of the sync

#### Scenario: Login on a full frame
- **WHEN** an account login fails because the frame already has the most sources it allows
- **THEN** the interface shows the text for that code in its language

#### Scenario: Insecure login answer
- **WHEN** the frame refuses a login with `nextcloud_insecure_login`
- **THEN** the interface says in its language that the server answered with an insecure address and points to the
  server's protocol settings

### Requirement: Safe start of an account login
While an account login is being started, the interface SHALL lock the "Connect" button and the address field, so that
one click and a double click both start one login. It SHALL open the login page only when its address uses `http` or
`https`.

#### Scenario: Double click on Connect
- **WHEN** the user double-clicks "Connect"
- **THEN** the frame receives one request to start a login and one approval page opens

#### Scenario: Login page with another scheme
- **WHEN** the frame reports a login page whose address uses neither `http` nor `https`
- **THEN** the interface opens nothing and shows an error

### Requirement: Plain http is pointed out
The interface SHALL warn that a connection is not encrypted both at the address field while an `http` address is
typed and on the card of each saved source whose server address uses `http`.

#### Scenario: Saved http source
- **WHEN** a source with an `http` server address is listed
- **THEN** its card shows the warning that the connection is not encrypted

### Requirement: Photo overview by album
The interface SHALL show the photos as grids of thumbnails grouped under album headings, filterable by visibility and sortable; filter and sort order SHALL apply within every album. Above the headings it SHALL show how many photos of the library match the filter. Even with 10,000 photos in one open album, scrolling SHALL stay smooth, so only the visible thumbnails may be loaded. Hidden photos SHALL be recognizable.

#### Scenario: Large library
- **WHEN** an open album contains 10,000 photos and the user scrolls through its grid
- **THEN** the interface loads only thumbnails in the visible area and responds without noticeable delay

#### Scenario: Tab open for hours
- **WHEN** the interface stays open for three hours without the library changing
- **THEN** the grids of the open albums still show all thumbnails without the user reloading

#### Scenario: Visibility filter within the albums
- **WHEN** the user chooses to see only hidden photos
- **THEN** every open album shows only its hidden photos, in the chosen sort order, and the count above the headings is the number of hidden photos in the library

#### Scenario: Empty library
- **WHEN** the library holds no photo
- **THEN** the overview shows no heading but the hint to upload photos or copy them over USB

### Requirement: Grids follow the layout
Every open grid SHALL show the thumbnails of its rows that are on screen, without the user scrolling, also right after a heading above it was folded or opened, a grid above it loaded more photos, a notice, panel or message above the overview appeared, closed or changed its height, or the window changed its size. Returning from the detail view SHALL bring the tile of that photo into view at its current place.

#### Scenario: Fold a heading above an open album
- **WHEN** `family` and `holiday` are open, the user has scrolled to the grid of `holiday` and folds `family`
- **THEN** the grid of `holiday` shows its thumbnails at its new place at once, without empty rows

#### Scenario: Grid above grows
- **WHEN** the grid of an upper open album loads more photos while the user looks at a lower one
- **THEN** the lower grid keeps showing the thumbnails of the rows on screen

#### Scenario: Notice above the overview closes
- **WHEN** an album is open, the user closes the notice above the overview that tells under which name the browser was paired, and scrolls
- **THEN** the grid shows the thumbnails of the rows on screen, without empty rows

#### Scenario: Panel above the overview closes without scrolling
- **WHEN** an album is open, the user opens the list of skipped files above the overview and closes it again, without scrolling
- **THEN** the grid shows the thumbnails of the rows on screen at once, without empty rows

### Requirement: Photo requests from the overview
The overview SHALL request the photos of an open album only when its grid comes near the visible area, with a first page of at most 60 photos. It SHALL run at most two photo list requests at a time for all albums together. An album without photos of its own that match the filter SHALL cost no photo list request.

#### Scenario: Reload with many open albums
- **WHEN** 20 albums are remembered as open and the user reloads the overview
- **THEN** at most two photo list requests run at a time, and only the albums near the visible area are requested

#### Scenario: Album without photos of its own
- **WHEN** `holiday` holds photos only in its sub-album `holiday/2024` and both are open
- **THEN** no photo list is requested for `holiday` itself

### Requirement: Album headings in the photo overview
The photo overview SHALL show one heading per album, nested as the album tree and indented by depth, in the order the frame sorts albums. Below an open heading the photos that lie directly in the album SHALL come first, then the headings of its sub-albums. Photos without an album SHALL have a heading of their own after all albums.

#### Scenario: Nested albums
- **WHEN** the library has photos in `holiday`, `holiday/2024` and `family`, and the user opens `holiday`
- **THEN** `family` and `holiday` are top-level headings, and below `holiday` its own photos come before the indented heading `2024`

#### Scenario: Photos without an album
- **WHEN** photos lie directly in the photo folder and the user opens the heading for photos without an album
- **THEN** that heading is the last one and shows exactly those photos

### Requirement: Folding album headings
Each album heading SHALL fold and unfold its photos and sub-albums. On the first visit in a browser every heading SHALL be folded; afterwards the browser SHALL remember per album whether it is open, also across reloads. A folded album SHALL NOT load photos. Without browser storage the overview SHALL work and start folded.

#### Scenario: First visit
- **WHEN** the user opens the photo overview in a browser for the first time
- **THEN** every album heading is folded and no photo list is requested

#### Scenario: Remembered state
- **WHEN** the user opens `holiday` and reloads the page
- **THEN** `holiday` is open again and every other album is still folded

#### Scenario: Source briefly unreachable
- **WHEN** `holiday` is open and its photos are missing from the album list for a while
- **THEN** `holiday` is open again once its photos are back

### Requirement: Album heading content
Each album heading SHALL show the album's name and the number of photos of the album and its sub-albums that match the visibility filter. An album without a matching photo in its branch SHALL NOT be shown while a visibility filter is set; the same SHALL hold for the heading for photos without an album.

#### Scenario: Count follows the filter
- **WHEN** `holiday` and its sub-albums hold 40 photos, 5 of them hidden, and the user chooses only hidden photos
- **THEN** the heading of `holiday` shows 5 photos

#### Scenario: Album without matching photos
- **WHEN** every photo of `family` is visible and the user chooses only hidden photos
- **THEN** the overview shows no heading for `family`

### Requirement: Album switch in the photo overview
After the switch on a heading has been used, the open grids SHALL show the new visibility of their photos without waiting for the regular check for library changes. The switch SHALL keep the focus after it is used. While a visibility filter is set, the switched heading SHALL stay in place until the filter or the sort order changes, even if no photo of its branch matches the filter any more.

#### Scenario: Grids follow the switch
- **WHEN** `holiday` is open and the user turns off its switch
- **THEN** the photos in the grid of `holiday` are marked as hidden before the next regular check for library changes

#### Scenario: Switch with a filter
- **WHEN** only hidden photos are shown, every photo of `holiday` is hidden by the album, and the user turns on its switch
- **THEN** the heading of `holiday` stays under the pointer with its switch focused and on, and its grid shows no photos

#### Scenario: Switch a sub-album with a filter
- **WHEN** only hidden photos are shown, `holiday` has no photos of its own, every photo of `holiday/2024` is hidden by the album, and the user turns on the switch of `holiday/2024`
- **THEN** the headings of `holiday` and `holiday/2024` both stay in place, and the switch of `holiday/2024` keeps the focus

### Requirement: Album headings for every screen and input
At 360 px width a heading of any depth and with a long name SHALL fit without horizontal scrolling. Every heading SHALL be announced as a heading at a level that follows its depth. Its fold button SHALL tell whether it is open, and the names of fold button and switch SHALL contain the album's path. Fold buttons and switches SHALL be reachable with Tab and work with Enter and Space.

#### Scenario: Deep album on a phone
- **WHEN** an album five levels deep with a name of 60 characters is open at 360 px width
- **THEN** its heading, count and switch are on screen without horizontal scrolling

#### Scenario: Fold with the keyboard
- **WHEN** the user moves to the fold button of `holiday` with Tab and presses Enter
- **THEN** `holiday` opens, its fold button tells that it is open, and the focus stays on it

### Requirement: Uploaded photos in the overview
After an upload through the interface, the heading of the album the photos went to SHALL be open, with the headings above it, and remembered as open, also when it is the heading for photos without an album.

#### Scenario: Upload on the first visit
- **WHEN** a user on their first visit uploads a photo without choosing an album
- **THEN** the heading for photos without an album is open and shows the photo

#### Scenario: Upload into a folded sub-album
- **WHEN** `holiday` and `holiday/2024` are folded and the user uploads a photo into `holiday/2024`
- **THEN** `holiday` and `holiday/2024` are open and the grid of `holiday/2024` shows the photo

### Requirement: Trash in the interface
When the trash holds photos, the photo overview SHALL say so with their number and size and SHALL list them with a thumbnail, name, album, deletion time, the deleting device and the date until which each is kept. A quarantined or damaged entry, or one without a thumbnail, SHALL show a placeholder without requesting an image, and a damaged one SHALL offer no restore. It SHALL be possible to restore single entries and all of them.

#### Scenario: Restore a deleted photo
- **WHEN** the user deletes a photo, opens the trash in the overview and chooses "Restore" for it
- **THEN** the photo is back in its album in the overview and the trash no longer lists it

#### Scenario: Quarantined entry
- **WHEN** the trash holds a quarantined photo
- **THEN** its row shows the placeholder and the browser requests no image for it

#### Scenario: Restore all
- **WHEN** the trash holds three photos and the user chooses "Restore all"
- **THEN** all three are back in the overview and the trash is no longer shown

### Requirement: Storage full and the trash
When an upload is refused because the storage is full, the interface SHALL say that photos deleted within the last day stay in the trash and that older ones are removed for room only when that frees enough.

#### Scenario: Upload refused with a recent trash
- **WHEN** an upload is refused with 507
- **THEN** the interface explains the full storage and the role of the trash in its language

### Requirement: Confirm a wider folder
When the frame refuses a change of a source with `account_login_required`, the source card SHALL say that a wider folder needs a Nextcloud login on this device and SHALL offer it. After a successful confirmation login it SHALL save the change again; after a failed one it SHALL show the error and keep the form as it is.

#### Scenario: Whole account confirmed
- **WHEN** the user sets the folder of an account to `/`, saves, chooses to confirm and approves the login as the same Nextcloud user
- **THEN** the card saves the folder `/` and shows it as saved

#### Scenario: Other account
- **WHEN** the confirmation login is approved as another Nextcloud user
- **THEN** the card shows the error for `other_account` in the interface language, and the folder is not saved

### Requirement: Folder of an account explained
At the folder of an account source the interface SHALL say that `/` shows the whole account, that every paired device sees the photos of the folder, that a wider folder needs a Nextcloud login on the device that sets it, and that a share link suits a frame others use.

#### Scenario: Folder field of an account
- **WHEN** the user edits the folder of an account source
- **THEN** the hint below the field says these four things in the interface language

### Requirement: Frame times in the interface
The interface SHALL show a photo's capture time, the display's next switching time, and today's sunrise and sunset in the frame's time zone from the state, followed by the zone's name when the browser is in another zone. If the browser does not know the frame's zone, it SHALL show them in its own zone with that zone's name. Times of events, such as pairing, last contact, deletion, synchronisation and update checks, SHALL stay in the browser's zone.

#### Scenario: Capture time from another zone
- **WHEN** the frame is in `Asia/Tokyo`, the browser in `America/New_York`, and the frame holds a photo's capture time as 21:30 in its zone
- **THEN** the photo detail shows 21:30 followed by the name of the frame's zone

#### Scenario: Next switching time from another zone
- **WHEN** the frame is in `Asia/Tokyo`, the browser in `America/New_York`, and the user switches the display off while the schedule switches it on at 00:00
- **THEN** the interface shows the display off until 00:00 followed by the name of the frame's zone

#### Scenario: Sun times from another zone
- **WHEN** the frame is in `Asia/Tokyo` with the dim mode "By the sun", the browser in `America/New_York`, and the sun sets at 16:30 in the frame's zone
- **THEN** the display schedule shows the sunset at 16:30 followed by the name of the frame's zone

#### Scenario: Browser in the frame's zone
- **WHEN** the browser is in the same time zone as the frame
- **THEN** capture time and next switching time appear without a zone name

#### Scenario: Zone unknown to the browser
- **WHEN** the frame reports a time zone that the browser does not know
- **THEN** capture time and next switching time appear in the browser's zone, each followed by the name of that zone

#### Scenario: Pairing time from another zone
- **WHEN** the frame is in `Asia/Tokyo` and the user, with the browser in `America/New_York`, paired a device at 09:00 browser time
- **THEN** the list of devices shows the pairing at 09:00, without a zone name

### Requirement: Polling while visible
The interface SHALL ask the frame for changes only while its tab is visible, and at once when the tab becomes visible again. It SHALL run at most one request of each kind of repeated request at a time, and SHALL give up on such a request after a time limit and ask again later.

#### Scenario: Hidden tab
- **WHEN** the tab with the sources section stays hidden for five minutes
- **THEN** the interface sends no repeated request to the frame meanwhile, and asks at once when the tab is shown again

#### Scenario: Request that hangs
- **WHEN** the frame accepts the connection of a state request but never answers
- **THEN** no second state request starts while it hangs, and after the time limit the interface asks again

### Requirement: Recovery after an outage
When a load in an open view failed because the frame could not be reached, the interface SHALL load it again within 30 seconds after the frame answers again, without the user reloading, also when the library and the settings did not change meanwhile. A successful load SHALL remove the error of its own failed load; an error of the user's action SHALL stay until the next action.

#### Scenario: Frame restarts while the settings are open
- **WHEN** the settings section is opened while the frame does not answer, and the frame then answers again
- **THEN** within 30 seconds the settings form appears and the error message is gone

#### Scenario: Photo overview after a restart
- **WHEN** the album list, the skipped files and the trash of the photo overview could not be loaded, and the frame answers again with the same library
- **THEN** within 30 seconds the overview shows its albums, skipped files and trash, and no error

#### Scenario: Action error stays
- **WHEN** revoking a device's pairing failed and a later load of the device list succeeds
- **THEN** the error of the revocation stays visible until the user's next action

### Requirement: Unreachable frame in the interface language
When a request cannot reach the frame, or its answer cannot be read, the interface SHALL say that the frame cannot be reached, in the interface language, and SHALL NOT show the browser's own error text.

#### Scenario: Network gone
- **WHEN** the interface is in German, the network connection to the frame is gone and the user saves the settings
- **THEN** the error says in German that the frame cannot be reached, and no English text of the browser appears

### Requirement: Late answers
An answer that the frame gives to a request started before a newer change of the same thing, before a change of filter or sort order, or for a photo that is no longer open SHALL NOT replace what the interface shows. A late answer to a save SHALL NOT open, switch or close the photo detail.

#### Scenario: Display switched during a poll
- **WHEN** a poll of the display state is on its way and the user switches the display off before it answers
- **THEN** the interface shows the display as off, also after the poll's answer arrives

#### Scenario: Device renamed during a poll
- **WHEN** a load of the device list is on its way and the user renames a device before it answers
- **THEN** the list keeps showing the new name

#### Scenario: Album switched during a load
- **WHEN** a load of the album list is on its way and the user hides an album before it answers
- **THEN** the album's switch stays off

#### Scenario: Another photo opened during a save
- **WHEN** the user hides a photo in the detail view and opens another photo before the frame answers
- **THEN** the detail keeps showing the other photo, and the grid shows the first one as hidden

#### Scenario: Detail closed during a save
- **WHEN** the user saves a comment and closes the detail before the frame answers
- **THEN** the detail stays closed

### Requirement: Photo pages stay complete
A reload of an open album's photos that becomes due while one for the same filter and sort order runs SHALL NOT discard the running one: the running reload SHALL complete and be followed by one more. A grid SHALL show each photo at most once. When renewing a page after an image error fails, a later image error on that page SHALL try again.

#### Scenario: Library changes every few seconds
- **WHEN** an open album has 1,000 loaded photos and the library version changes every 10 seconds while the reload takes longer than that
- **THEN** each reload completes, and the grid shows every photo of the album

#### Scenario: Photo moves between pages
- **WHEN** a photo moves from a later page to an earlier one between the loads of two pages
- **THEN** the grid shows it once

#### Scenario: Renewal failed
- **WHEN** an image of a page fails, the renewal of that page fails as well, and later another image of that page fails
- **THEN** the interface renews the page again

### Requirement: Cancel and retry uploads
While files are uploaded, the upload dialog SHALL offer to cancel: files not fully sent SHALL be aborted, and files fully sent SHALL finish. A file that failed or was cancelled before it was fully sent SHALL be retryable without choosing it again. A file that was fully sent without an answer SHALL NOT be retried, automatically or by a button, and SHALL say that the frame may have taken it.

#### Scenario: Cancel during an upload
- **WHEN** the user uploads ten photos and chooses Cancel while the third is being sent
- **THEN** the photos already uploaded stay, the third and the rest are not uploaded, and each of them offers to try again

#### Scenario: Retry after a network error
- **WHEN** the connection drops while a photo is being sent, comes back, and the user chooses to try that photo again
- **THEN** the photo is uploaded once and appears in the overview

#### Scenario: Sent without an answer
- **WHEN** a photo was fully sent and the frame's answer does not arrive
- **THEN** the file says that the frame may have taken it and to check the overview, and offers no retry

### Requirement: Drafts until reload
Unsaved input in the settings form, in a source's settings and in a photo's comment SHALL stay as a draft when the user leaves the section, closes the detail or opens another photo, until the page reloads. A draft SHALL count as unsaved input for the reload after a frame update, also while its view is not shown. Saving SHALL send only the fields the user changed.

#### Scenario: Back to the settings
- **WHEN** the user changes the interval in the settings without saving, goes to the photos and back to the settings
- **THEN** the interval field shows the changed value, and Save is offered

#### Scenario: Comment of another photo
- **WHEN** the user types a comment for one photo without saving, opens another photo and then the first one again
- **THEN** the comment field of the first photo shows the typed text

#### Scenario: Source draft and a frame update
- **WHEN** the user changes a source's interval without saving, goes to the photos, and the frame updates itself
- **THEN** the interface does not reload by itself and shows the notice to reload

#### Scenario: Other field changed on the frame
- **WHEN** the user has a draft with a changed interval, the language is changed on another device, and the user saves
- **THEN** the frame stores the new interval and keeps the language set on the other device

### Requirement: Discard a draft
Every form that holds a draft SHALL show a "Discard changes" control next to its Save button. Choosing it SHALL drop the draft and show the values the frame has.

#### Scenario: Discard the settings draft
- **WHEN** the user has changed the interval without saving and chooses "Discard changes"
- **THEN** the interval field shows the frame's interval again, and neither Save nor "Discard changes" is offered

### Requirement: Accepted invitation
"Invite device" SHALL be offered only after the list of paired devices has loaded. The interface SHALL show an invitation as accepted only for a device that the current device invited and that was not in the list of paired devices loaded right after the invitation was created. A pairing by code or by the frame's QR code SHALL NOT count as accepted.

#### Scenario: Invite before the list has loaded
- **WHEN** the devices section is opened and the list of paired devices has not loaded yet
- **THEN** "Invite device" is not offered

#### Scenario: Another device pairs by code meanwhile
- **WHEN** an invitation is shown and another device pairs with the code on the frame
- **THEN** the new device appears in the list, and the invitation keeps showing its QR code and link

#### Scenario: Invitation redeemed
- **WHEN** an invitation is shown and another device redeems it
- **THEN** within 30 seconds the invitation shows that this device was paired, under its name

### Requirement: Selection across filter and sort
A change of the visibility filter or the sort order SHALL keep the selected photos selected, also those the overview no longer shows. The selection bar SHALL count all selected photos, and a batch action SHALL apply to all of them.

#### Scenario: Filter changed with a selection
- **WHEN** the user selects two visible photos and one hidden photo and then chooses to see only visible photos
- **THEN** the selection bar still says three photos are selected, and "Hide" applies to all three

### Requirement: Limits shared with the frame
Every limit the interface checks or states (the allowed ranges of numbers, the longest names, comments and album names) SHALL be the frame's own. A text field SHALL accept no more characters than the frame stores for it.

#### Scenario: Long frame name
- **WHEN** the user types a frame name of 70 characters
- **THEN** the field holds the first 64, and saving it is accepted by the frame

### Requirement: Place search in the interface
The frame's place SHALL be chosen by typing at least 2 characters of its name. The interface SHALL ask the frame's place search after a pause in typing, show up to 10 places with name, region and country, and take the chosen one with its coordinates. It SHALL show the chosen place and SHALL load nothing from another server.

#### Scenario: Pick a place
- **WHEN** the user types "kass" into the place field and chooses "Kassel, Hesse, Germany"
- **THEN** the field shows that place, and saving stores it with its coordinates

#### Scenario: Equal names
- **WHEN** the user types "neustadt"
- **THEN** the list shows each place with its region and country, so that equal names can be told apart

#### Scenario: Nothing found
- **WHEN** the user types a name that matches no place
- **THEN** the list says that no place was found, and the stored place is unchanged

#### Scenario: Mode sun without a place
- **WHEN** the user chooses "By the sun" on a frame without a place and has not picked one
- **THEN** saving is not possible, and the place field says that a place is needed

### Requirement: Videos in the overview
The overview SHALL show a video by its thumbnail with a play symbol and its length in minutes and seconds, so that
videos and photos can be told apart. Selecting, hiding, deleting and moving to the trash SHALL work for videos as for
photos.

#### Scenario: Clip in the grid
- **WHEN** the overview shows a video of 75 seconds
- **THEN** its tile shows the thumbnail with a play symbol and "1:15"

### Requirement: Video in the detail view
The detail view of a video SHALL play it muted with the browser's controls, in the frame's aspect ratio with the same
black borders as the frame. It SHALL show the frame's part; where a section zooms in further than filling the frame's
aspect ratio needs, it SHALL show the smallest part around it that fills that ratio. Its data SHALL include the length.

#### Scenario: Open a clip
- **WHEN** the user opens a video in the detail view
- **THEN** the video can be played there without sound until the user turns it up, and the part shown is the one the
  frame shows

#### Scenario: Clip with a zoomed section
- **WHEN** the user opens a video whose section has the zoom 1.5
- **THEN** the detail view shows a larger part of the video than the frame, centred on the frame's part, and the
  section editor shows the zoom

### Requirement: Sound of videos in the interface
The settings SHALL offer "Sound of videos" as a switch for `videoSound`, with the note that the frame plays at
Android's media volume and stays silent while the display is off or dark.

#### Scenario: Switch on the sound
- **WHEN** the user switches on "Sound of videos" and saves
- **THEN** `videoSound` is on, and the next video on the frame plays with sound

### Requirement: Rotate in the section editor
The section editor SHALL offer "Rotate left" and "Rotate right", for photos and videos. Each SHALL turn the picture in the viewport by a quarter turn at once, counterclockwise or clockwise, with the section turning with it, and the zoom range and the warning SHALL follow the turned picture. "Save" SHALL store rotation and section together, closing without saving SHALL keep both, and "Automatic" SHALL remove only the section.

#### Scenario: Turn a photo and save
- **WHEN** the user opens the editor for a landscape photo of 4000×3000 pixels, chooses "Rotate right" and saves
- **THEN** the frame shows the photo turned clockwise, and the detail view shows it turned with the dimensions 3000 × 4000

#### Scenario: Turn and cancel
- **WHEN** the user chooses "Rotate left" in the editor and closes it without saving
- **THEN** the photo's rotation and section are unchanged

#### Scenario: Turned section stays on the spot
- **WHEN** the editor shows a photo with a section on a face near the top and the user chooses "Rotate right"
- **THEN** the viewport shows the turned photo with the face still in view, now near the right edge of the photo

#### Scenario: Automatic after turning
- **WHEN** the user chooses "Rotate right", then "Automatic", and saves
- **THEN** the photo has the new rotation and no section, and the fill mode applies to the turned photo

#### Scenario: Turn on the phone
- **WHEN** the editor is open at 360 px width
- **THEN** "Rotate left" and "Rotate right" are visible without horizontal scrolling and at least 44 px high and wide

### Requirement: Turned video in the detail view
The detail view SHALL play a video with its own rotation turned, with the same part and the same black borders as the frame and muted until the user turns the sound on. Its controls for playing, pausing and sound SHALL stay upright and inside the visible box.

#### Scenario: Open a turned clip
- **WHEN** the user opens a video with the rotation 90 in the detail view
- **THEN** the video plays turned clockwise as the frame shows it, and play, pause and sound can be used with upright controls

### Requirement: Skipped files with the same path
The list of skipped files SHALL show every skipped file, also when two sources skipped a file with the same relative path. Such a list SHALL NOT break the photo view.

#### Scenario: Same path in two sources
- **WHEN** two sources each skipped a file with the same relative path
- **THEN** the list of skipped files shows both entries and the photo view keeps working

### Requirement: Stale unauthorized answer
A 401 answer SHALL end the pairing in the interface only if the token the request was sent with is still the stored token. A 401 for a token that has been replaced since SHALL leave the stored token and the session as they are.

#### Scenario: Slow request after pairing again through a link
- **WHEN** a request sent with an old token answers 401 after the browser was paired again through a pairing link
- **THEN** the new token stays stored and the interface stays paired

### Requirement: Restart notice with a slow frame
While the safe mode banner says that the frame restarts, the interface SHALL ask the frame again only when no earlier ask is still running, so that an answer slower than the restart poll is applied.

#### Scenario: State answers after three seconds
- **WHEN** the frame restarted in normal mode and each `/state` answer takes three seconds
- **THEN** the banner disappears once an answer reports normal mode

### Requirement: Comment error stays with its photo
An error from saving a comment SHALL be shown only while the photo it was saved for is open. The draft of that photo SHALL stay.

#### Scenario: Save fails after opening another photo
- **WHEN** the user saves a comment, opens another photo, and the save then fails
- **THEN** the other photo shows no error, and the draft of the first photo is kept

### Requirement: Paired-as notice after the pairing is lost
When the pairing ends in the interface, the notice under which name the device was paired SHALL go with it.

#### Scenario: Paired again with a code
- **WHEN** the device was paired through a link, the pairing was lost, and the user pairs again with a code
- **THEN** no notice names the earlier device

### Requirement: Focus on the display controls
The display switch and the brightness slider SHALL keep the keyboard focus while their request runs. They SHALL be marked as busy instead of disabled; a click on the switch SHALL do nothing meanwhile, and the latest change of the slider SHALL be sent after the running request.

#### Scenario: Switch the display with the keyboard
- **WHEN** the user switches the display with the keyboard
- **THEN** the focus stays on the switch during and after the request

#### Scenario: Slider moved during a request
- **WHEN** the user changes the brightness again while the previous change is being sent
- **THEN** the focus stays on the slider and the frame ends at the latest level

### Requirement: New share stays visible
After a share was added, an answer of a sources poll that started before the add SHALL NOT replace the list.

#### Scenario: Poll running while a share is added
- **WHEN** a sources poll is running while the user adds a share, and the poll answers after the add without it
- **THEN** the new source stays in the list

### Requirement: Oversized video refused before the upload
The upload SHALL refuse a video file over the frame's video size limit in the list of files, with the text for a video that is too large, before any of it is sent, and SHALL NOT offer to try it again.

#### Scenario: Video over the limit
- **WHEN** the user adds a video file larger than 1 GiB to the upload
- **THEN** the list marks it as too large at once, and the upload sends nothing for it

### Requirement: Input during a save
Input typed into the settings form or a source's settings while a save runs SHALL stay in the form as a draft, and Save SHALL be offered for it. Fields the user did not change meanwhile SHALL show the frame's answer. The same SHALL hold for a source's settings that are saved after the confirmation login.

#### Scenario: Settings typed during a slow save
- **WHEN** the user saves a changed interval and types a new name for the frame before the answer arrives
- **THEN** the name field keeps the typed name, the interval is saved, and Save is offered

#### Scenario: Source changed during the confirmation login
- **WHEN** a wider folder waits for the confirmation login and the user changes the source's name in the form before the login succeeds
- **THEN** the frame stores the folder, the form keeps the typed name, and Save is offered

### Requirement: Dim time of a day without blocks
Deleting the last block of a day SHALL also remove the day's dim time.

#### Scenario: Day switched off
- **WHEN** Sunday holds one block and the dim time 21:00 and the user deletes the block
- **THEN** no message appears at Sunday, and saving stores Sunday without windows and without a dim time

### Requirement: Pressing and dragging a block
Pressing a block SHALL select it without changing its times. The times SHALL change only once the pointer has moved at least 4 pixels to the side. A drag that ends where it began or that the browser cancels SHALL leave the block as it was.

#### Scenario: Press with a slight movement
- **WHEN** the user presses the block Monday 06:40–08:00, the pointer moves by one pixel and is released
- **THEN** the block is selected and still lies at 06:40–08:00

### Requirement: Scrolling over the week grid
A vertical swipe that starts on a block SHALL scroll the page and SHALL NOT change the block.

#### Scenario: Swipe over the blocks on a phone
- **WHEN** the user swipes up on a phone with the finger on Wednesday's block
- **THEN** the page scrolls, and Wednesday's block keeps its times

### Requirement: Typed times that give no block
A typed start or end that does not give a valid block SHALL stay in its field with a message saying that the end must be after the start, and saving SHALL be blocked until both fields give a block. Selecting another block or discarding the changes SHALL drop the typed text.

#### Scenario: Start typed first
- **WHEN** a block lies at 08:00–09:00 and the user types 16:00 as its start and then 22:30 as its end
- **THEN** after the start the message shows and saving is blocked, and after the end the block lies at 16:00–22:30 without a message

#### Scenario: Left invalid
- **WHEN** the user types 16:00 as the start of the block 08:00–09:00 and discards the changes
- **THEN** the fields show 08:00 and 09:00 without a message

### Requirement: Comment changed elsewhere
While the comment field of an open detail view holds no unsaved input, it SHALL show a comment changed on another device as soon as the interface has it. Unsaved input SHALL stay.

#### Scenario: Comment from another phone
- **WHEN** a photo's detail view is open without typed input and another device saves the comment "Summer"
- **THEN** the field shows "Summer" without reopening the detail

#### Scenario: Comment from another phone while typing
- **WHEN** the user has typed a comment without saving and another device saves the comment "Summer"
- **THEN** the field keeps the typed text

### Requirement: Account login goes on
A login that waits for the user's approval SHALL go on while another section is shown and after a request that did not reach the frame, until it is approved, fails, expires or is cancelled. This SHALL hold for a new account and for the confirmation of a wider folder. When the user comes back, the section SHALL show the login as waiting or its result.

#### Scenario: Other section during the login
- **WHEN** the user starts a login for an account, opens the photos, approves the login and returns to the sources
- **THEN** the account is among the sources

#### Scenario: Other section during the confirmation
- **WHEN** a wider folder waits for its confirmation, and the user opens the photos, approves the login and returns to the sources
- **THEN** the frame stores the wider folder

#### Scenario: Short network problem
- **WHEN** the frame is unreachable for a few seconds while a login waits, and the user approves it afterwards
- **THEN** the login ends successfully, without an error in between

### Requirement: Upload dialog and the browser's close
While files are sent, the upload dialog SHALL stay open also when the browser closes it by itself, and SHALL treat this like Cancel. When it closes at any other time, "Upload" SHALL open it again.

#### Scenario: Escape several times
- **WHEN** the user presses Escape three times while a photo is being sent
- **THEN** the dialog is either open with the outcome of each file, or closed, and "Upload" opens it again

### Requirement: Slider drag during a request
The brightness slider SHALL keep the value of a drag that began while an earlier change was being sent, also when that request ends.

#### Scenario: Next drag before the answer
- **WHEN** the user sets 60 %, and drags on to 80 % without letting go while the frame answers
- **THEN** the slider stays at 80 %

### Requirement: Slider dragged back
When the brightness slider is dragged away and back to where it began before it is let go, it SHALL show the frame's brightness again from then on.

#### Scenario: Changed elsewhere after a drag without a change
- **WHEN** the user drags the slider from 50 % to 80 % and back to 50 %, lets go, and the brightness is then set to 70 % on another device
- **THEN** the slider shows 70 %

### Requirement: Hidden dim times
In the dim mode `sun` a dim time that the grid hides SHALL NOT block saving. Saving SHALL remove the dim times that lie in no block of their day and keep the others.

#### Scenario: Block shortened past a hidden dim time
- **WHEN** Monday has the dim time 21:00, the dim mode is "By the sun", and the user shortens Monday's block to end at 20:00 and saves
- **THEN** no message appears, and the frame stores the block and no dim time for Monday

#### Scenario: Back to a fixed time before saving
- **WHEN** the user does the same and chooses "At a fixed time" before saving
- **THEN** Monday is marked with the message about the dim time and its field is shown

### Requirement: Resizing short blocks
Every block SHALL be resizable by dragging its ends, down to 15 minutes, with the mouse and, once the block is selected, with a finger. The selected block SHALL show where its ends can be dragged.

#### Scenario: One hour with the mouse
- **WHEN** a new block lies at 08:00–09:00 and the user drags its right end one hour to the right
- **THEN** the block lies at 08:00–10:00

#### Scenario: One hour with a finger
- **WHEN** the selected block 08:00–09:00 is shown 360 px wide and the user drags from just right of it by three hours to the right
- **THEN** the block starts at 08:00 and ends at 12:00

### Requirement: Touching short blocks
A block narrower than 44 px SHALL take a touch in an area of 44 × 44 px around it that lies within its day. A touch on a block SHALL belong to that block; between two blocks the nearer one SHALL take it.

#### Scenario: Finger beside a block of 15 minutes
- **WHEN** the grid is 360 px wide and the user taps 15 px beside the middle of the block 12:00–12:15
- **THEN** the block is selected

### Requirement: One block per Delete
One press of the Delete key SHALL remove one block, also while the key is held. Afterwards the focus SHALL be on the "+" of the same day.

#### Scenario: Delete held down
- **WHEN** Monday has three blocks and the user holds Delete on the first one
- **THEN** two blocks remain and the focus is on Monday's "+"

### Requirement: Browser shortcuts in the week grid
A key pressed together with Alt, Ctrl or Meta SHALL NOT change the schedule and SHALL keep its meaning in the browser.

#### Scenario: Back in the history
- **WHEN** a block has the focus and the user presses Alt and the left arrow
- **THEN** the block keeps its times

### Requirement: Errors of the week fields for screen readers
The start, end and dim fields of the week grid SHALL be marked as invalid while the day breaks a rule about them or the frame refused them, and SHALL refer to that message. The dim field SHALL also refer to the hint about dimming.

#### Scenario: Dim time outside the block
- **WHEN** the user sets Wednesday's dim time to 23:00 with a block until 22:00
- **THEN** the dim field is marked as invalid, and its description contains the message at Wednesday

#### Scenario: Brightness not allowed
- **WHEN** the frame may not change its brightness
- **THEN** the description of the dim field says so

### Requirement: Place field without a choice
When the place field loses the focus without a choice from the list, it SHALL show the place of the form again, or nothing if there is none.

#### Scenario: Typed and left
- **WHEN** the frame's place is Kassel and the user types "Berl" and goes to the next field
- **THEN** the field shows Kassel again

### Requirement: Selection during a batch action
A batch action SHALL remove only its own photos from the selection. The selection mode SHALL end only if nothing else is selected.

#### Scenario: Photo selected while others are hidden
- **WHEN** the user hides two selected photos and selects a third before the frame has answered
- **THEN** the third stays selected and the selection bar says one photo is selected

### Requirement: Week grid of the schedule
The interface SHALL show the week as a grid: a row for each day from Monday to Sunday, a time axis from 00:00 to 24:00, and each window as a block from its start to its end, also when the schedule is off. A day's dim time SHALL appear as a mark inside its block. Windows across midnight SHALL appear as a block at the end of one day and one at the start of the next.

#### Scenario: Two windows
- **WHEN** Tuesday holds `06:30-07:15` and `16:00-22:30`
- **THEN** the grid shows two blocks on Tuesday, 06:30–07:15 and 16:00–22:30

#### Scenario: Schedule off
- **WHEN** the schedule is off
- **THEN** the grid still shows the week, marked as not active

#### Scenario: Narrow screen
- **WHEN** the interface is 360 pixels wide
- **THEN** the grid fits the width without horizontal scrolling of the page, and every block can be selected

### Requirement: Editing blocks
A block SHALL be movable and resizable at its start or end by mouse, touch and keyboard, snapping to 15 minutes and staying within its day. The selected block SHALL show its start and end in time fields for exact minutes. A double click on a free spot or the day's "+" SHALL add a block of one hour; "Delete" or the Delete key SHALL remove the selected block. The selected day SHALL offer a field for its dim time.

#### Scenario: Move
- **WHEN** the block Monday 06:00–08:00 is dragged 37 minutes to the right
- **THEN** it lies at 06:30–08:30

#### Scenario: Edge of the day
- **WHEN** the block Monday 22:00–23:30 is moved past the end of the day
- **THEN** it lies at 22:30–24:00 and keeps its length

#### Scenario: Exact time
- **WHEN** the user selects a block and types 06:40 as its start
- **THEN** the block starts at 06:40

#### Scenario: New block
- **WHEN** the user double-clicks Tuesday at 13:20 on a free spot
- **THEN** a block 13:15–14:15 appears and is selected

#### Scenario: Keyboard
- **WHEN** a block has the focus and the arrow keys are pressed
- **THEN** it moves by 15 minutes per press, and with the Shift key its end changes instead

### Requirement: Copying a day
The interface SHALL copy a day's blocks and dim time to chosen other days, replacing what those days held.

#### Scenario: Monday to the workdays
- **WHEN** Monday holds `06:30-07:15` and `16:00-22:30` with the dim time 21:30 and is copied to Tuesday to Friday
- **THEN** Tuesday to Friday hold exactly these blocks and this dim time

### Requirement: Checking the week while editing
After each change the interface SHALL check the week by the rules of the display schedule. A day that breaks one SHALL be marked with a message naming the rule, and saving SHALL be blocked until it is fixed. A 400 from the frame SHALL show its message at the day it names.

#### Scenario: Overlapping blocks
- **WHEN** Monday has a block 07:00–09:00 next to 06:00–08:00
- **THEN** Monday is marked with a message about overlapping windows and saving is blocked

#### Scenario: Fifth block
- **WHEN** Thursday holds four blocks and the user adds another
- **THEN** Thursday is marked with a message about at most four windows and saving is blocked

#### Scenario: Empty week
- **WHEN** the user deletes every block
- **THEN** the grid says that the week needs at least one window and saving is blocked

#### Scenario: Dim time left outside
- **WHEN** Wednesday's dim time is 21:00 and the user shortens the block to end at 20:00
- **THEN** Wednesday is marked with a message about the dim time and saving is blocked

### Requirement: Today and the current time in the week grid
The week grid SHALL highlight today's row and show the current time as a line, both in the frame's time zone as in Frame times in the interface, with the zone's name when the browser is in another zone. Highlight and line SHALL move on without reloading, at the latest a minute after each full minute, and SHALL NOT take input or end a selection, focus or drag.

#### Scenario: Frame in another zone
- **WHEN** the frame is in `Asia/Tokyo`, the browser in `America/New_York`, and it is Tuesday 01:00 in Tokyo
- **THEN** the row of Tuesday is highlighted, and the line stands at 01:00 with the name of the frame's zone

#### Scenario: Midnight
- **WHEN** the settings are open over midnight from Sunday to Monday
- **THEN** within a minute the highlight moves from Sunday to Monday

#### Scenario: Drag over a minute change
- **WHEN** a block is dragged while a full minute passes
- **THEN** the drag goes on and the block stays selected
