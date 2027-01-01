# slideshow-display Specification

## Purpose
Shows the library's visible photos on the frame as a smooth fullscreen slideshow, even on old, weak Android hardware.

## Requirements

### Requirement: Change photos in fullscreen
The frame SHALL show the library's visible photos one after another in fullscreen and switch to the next photo after the configured interval. A video SHALL stay until it has played to its end, and at least for the interval (see `video-playback`). After the last photo the slideshow SHALL start over from the beginning.

#### Scenario: Change after interval
- **WHEN** the interval is set to 30 seconds and a photo has been shown for 30 seconds
- **THEN** the frame shows the next visible photo

#### Scenario: Video longer than the interval
- **WHEN** the interval is set to 30 seconds and the item on screen is a video of 90 seconds
- **THEN** the frame shows the next visible item when the video has ended

#### Scenario: Wrap-around
- **WHEN** the last photo of the order has been shown and the interval expires
- **THEN** the slideshow starts again with the first photo of the order

### Requirement: Order
The frame SHALL support the orders `shuffle` (default) and `chronological` (by capture date, falling back to file date). With `shuffle`, every visible photo SHALL be shown once per pass before any repeats.

#### Scenario: Shuffle without repeats within a pass
- **WHEN** 10 photos are visible and the order is `shuffle`
- **THEN** in the first 10 changes every photo appears exactly once

#### Scenario: Chronological
- **WHEN** the order is `chronological`
- **THEN** the photos appear in ascending order of capture date

### Requirement: Transitions
The change SHALL happen with the configured transition: `fade` (crossfade, default), `slide` or `none`. The transition duration SHALL be configurable. With a transition duration of 0 the change SHALL happen immediately.

#### Scenario: Crossfade
- **WHEN** the transition `fade` is configured with 1500 ms
- **THEN** the new photo fades in over the old one for 1500 ms, without a black frame in between

### Requirement: Smooth display on weak hardware
Transitions SHALL run without visible stutter on the reference devices (Frameo `PFF_1024`, Android 6.0.1; Lenovo Yoga Tablet 2 1050F, Android 5.0.1). Decoding the next photo SHALL NOT delay a running transition. If a device cannot show a transition smoothly, the frame SHALL change photos instantly instead and keep them sharp; the chosen transition in the settings SHALL stay as it is.

#### Scenario: Next photo is prepared
- **WHEN** a change is due
- **THEN** the next photo is already decoded and the transition starts without waiting

#### Scenario: Frame rate during a transition
- **WHEN** a crossfade runs on a device whose GPU manages it, such as the Lenovo
- **THEN** at most 5 % of the frames are dropped during the transition (measured with `dumpsys gfxinfo` or equivalent)

#### Scenario: A GPU that cannot fade
- **WHEN** blending two textures of the screen's size takes the display more than half a refresh interval per frame
- **THEN** the frame changes photos instantly from then on, also after a restart, and the setting for the transition is unchanged

#### Scenario: A GPU that can fade
- **WHEN** blending two textures of the screen's size takes at most half a refresh interval per frame
- **THEN** the frame shows the transition as set

#### Scenario: Trying again
- **WHEN** the user changes the transition or its duration while the frame changes photos instantly
- **THEN** the frame shows the transition again and measures it anew

### Requirement: Memory limits
The slideshow SHALL get by with the heap of the reference devices. Photos SHALL be loaded into memory at screen resolution instead of original size, and at most the current and the next photo SHALL be held as bitmaps.

#### Scenario: Large photo
- **WHEN** a photo with 48 megapixels is shown
- **THEN** the app does not crash and the photo appears at screen resolution

#### Scenario: Endurance run
- **WHEN** the slideshow runs for 24 hours with an interval of 5 seconds
- **THEN** memory use does not grow steadily and the app keeps running

### Requirement: Fill mode
The frame SHALL support the fill modes `auto` (crops at most a quarter, default), `fill` (fills the screen, cropped) and `fit` (fully visible, with borders). The fill mode SHALL apply to every photo without a section of its own. The photo's aspect ratio SHALL NOT be distorted in the process, and borders SHALL be black.

#### Scenario: Portrait with fill
- **WHEN** a portrait photo is shown on a landscape display in `fill` mode
- **THEN** the photo fills the width and is cropped centered at the top and bottom

#### Scenario: Portrait with fit
- **WHEN** the same photo is shown in `fit` mode
- **THEN** the whole photo is visible and borders remain on the left and right

#### Scenario: Portrait with auto
- **WHEN** the same photo is shown in `auto` mode
- **THEN** three quarters of its height are visible, cropped centered at the top and bottom, and black borders remain on the left and right

### Requirement: Automatic presentation
In the fill mode `auto`, the frame SHALL show a photo as large as possible while cropping at most 25 % of it in the direction in which it does not fit the screen; the rest of the difference SHALL become black borders. A photo that `fill` crops by at most 25 % SHALL fill the screen as in `fill`. The visible part SHALL be centered on the photo's center.

#### Scenario: Portrait photo on a landscape frame
- **WHEN** a photo of 3000×4000 pixels is shown in `auto` on a screen of 1920×1200
- **THEN** the middle 75 % of its height are visible at a height of 1200 pixels, and black borders of 360 pixels remain on the left and on the right

#### Scenario: Landscape photo close to the screen's format
- **WHEN** a photo of 4000×3000 pixels is shown in `auto` on a screen of 1920×1200
- **THEN** it fills the screen and is cropped centered at the top and bottom, as in `fill`

#### Scenario: Panorama
- **WHEN** a photo of 6000×2000 pixels is shown in `auto` on a screen of 1920×1200
- **THEN** the middle 75 % of its width are visible across the full width, and black borders remain at the top and bottom

### Requirement: Section of a photo
A photo with a section SHALL be shown with that section, whatever the fill mode. A section is a focus point (fractions of width and height) and a zoom. Zoom 1 SHALL fill the screen as `fill` does, a smaller zoom SHALL show more of the photo with black borders, down to the whole photo, and a larger zoom SHALL show a detail. The visible part SHALL be centered on the focus point.

#### Scenario: Head instead of the middle
- **WHEN** a portrait photo on a landscape frame has the section x 0.5, y 0.2, zoom 1
- **THEN** the frame fills the screen with the part around the upper fifth of the photo instead of its middle

#### Scenario: Zoom on a detail
- **WHEN** a photo of 4800×3000 pixels has the section x 0.7, y 0.6, zoom 2 on a screen of 1920×1200
- **THEN** the frame shows a part of half its width and height, centered on the focus point, across the whole screen

#### Scenario: Zoomed out
- **WHEN** a portrait photo on a landscape frame has a zoom below the one at which it is fully visible
- **THEN** the frame shows the whole photo with black borders, as in `fit`

### Requirement: Section at the edge of the photo
If the visible part centered on the focus point would reach past an edge of the photo, the frame SHALL move it inward until it touches that edge, so that no border appears where the photo could fill the screen. In a direction in which the photo is smaller than the screen, the photo SHALL be centered between two black borders.

#### Scenario: Focus point in the corner
- **WHEN** a photo of 4800×3000 pixels has the section x 0, y 0, zoom 2 on a screen of 1920×1200
- **THEN** the frame shows the top left quarter of the photo across the whole screen, without a border

#### Scenario: Borders and focus point
- **WHEN** a portrait photo on a landscape frame has the section x 0.1, y 0.5 and a zoom at which it is narrower than the screen
- **THEN** the photo stands in the middle of the screen with borders of equal width on both sides

### Requirement: Section across screen formats
A section SHALL keep its focus point when the frame's orientation or screen changes. Its zoom SHALL then be limited to the range that the new screen allows, from the whole photo visible to the largest zoom of `photo-library`. The section itself SHALL stay stored unchanged.

#### Scenario: Switch to landscape
- **WHEN** a photo of 4000×3000 pixels has the section x 0.3, y 0.5, zoom 0.5, set on a screen of 1920×1200 in `portrait`, and the frame switches to `landscape`
- **THEN** the frame shows the whole photo, the smallest zoom the landscape screen allows, and after switching back it shows it with zoom 0.5 again

#### Scenario: Switch to portrait
- **WHEN** a photo of 4000×3000 pixels has the section x 0.3, y 0.5, zoom 2 on a screen of 1920×1200 and the frame switches from `landscape` to `portrait`
- **THEN** the frame shows it around the same focus point with zoom 2

### Requirement: Current part of the photo on screen
When the photo on screen shows a part made for an older section, rotation, fill mode or orientation, the frame SHALL render its current part at once and switch to it as soon as it is ready, while the photo is still on screen. This SHALL hold for a section set or removed or a rotation changed while the photo is on screen and for a photo brought back by a step. The switch SHALL NOT start the photo's interval over.

#### Scenario: Section of the photo on screen
- **WHEN** a client sets a section on the photo on screen
- **THEN** within a few seconds the frame shows that photo with the new section, and the next photo follows after the interval that was already running

#### Scenario: Back with previous
- **WHEN** a photo's section changed while another photo was on screen, and the user steps back to it with "previous"
- **THEN** the frame shows the photo, and within a few seconds it shows it with the new section, not the old part for as long as it stays on screen

#### Scenario: Section removed on screen
- **WHEN** a client removes the section of the photo on screen
- **THEN** within a few seconds the frame shows that photo in the fill mode again

#### Scenario: Next photo before the switch
- **WHEN** the slideshow moves on before the new part of the photo on screen is ready
- **THEN** the next photo appears as usual, and the photo shows its new part when it appears again

#### Scenario: Photo on screen turned
- **WHEN** a client sets the rotation 90 on the photo on screen
- **THEN** within a few seconds the frame shows that photo turned, and the next photo follows after the interval that was already running

#### Scenario: Video playing turned
- **WHEN** a client sets the rotation 180 on the video that is playing
- **THEN** the video goes on playing, turned upside down from then on, without starting over

### Requirement: Orientation of the frame
The frame SHALL ask the system for the configured format, `landscape` (default) or `portrait`, and run in it where the system allows it. Within the format it MAY follow the orientation sensor, that is, rotate by 180°. A change of format SHALL take effect without restarting the app.

#### Scenario: Switch to portrait
- **WHEN** the orientation is changed from `landscape` to `portrait`
- **THEN** the slideshow keeps running in portrait without a restart, and the photos are rendered again for the new format

### Requirement: Orientation from EXIF
Photos SHALL be shown rotated according to their EXIF orientation.

#### Scenario: Rotated phone photo
- **WHEN** a photo has EXIF orientation 6 (90° clockwise)
- **THEN** it appears upright

### Requirement: Clock overlay
The frame SHALL show a clock with date, which can be switched off, over the photo. Position (four corners), size, 12- or 24-hour format and the date's language SHALL be configurable. The clock SHALL be legible on bright and dark photos alike.

#### Scenario: Minute change
- **WHEN** the clock is on and a new minute begins
- **THEN** the clock shows the new time within one second at the latest

#### Scenario: Clock off
- **WHEN** the clock is switched off in the settings
- **THEN** it disappears without restarting the app

### Requirement: Operation on the frame
Swiping left or right SHALL switch to the next or previous photo. A tap SHALL show a hint for a few seconds, with pause/resume, the frame's name, the address of the admin interface, a valid pairing code and the matching QR code.

#### Scenario: Swipe back
- **WHEN** the user swipes right
- **THEN** the frame shows the previous photo and the interval starts over

#### Scenario: Pause
- **WHEN** the user pauses
- **THEN** the current photo stays until the user resumes playback

#### Scenario: Hint with QR code
- **WHEN** the user taps the frame
- **THEN** the hint shows a QR code next to name, address and code, which a phone's camera app reads from one meter away

### Requirement: Empty state
If there are no visible photos, the frame SHALL show a hint on how to add photos. It SHALL include the address of the admin interface, and the pairing code and QR code as long as no device is paired yet.

#### Scenario: New frame
- **WHEN** the app starts without photos for the first time
- **THEN** the frame shows the address of the admin interface, the pairing code and the QR code

### Requirement: Apply changes without restart
New, hidden or deleted photos and changed settings SHALL take effect at the next change at the latest, without the app restarting.

#### Scenario: Album hidden
- **WHEN** an album is hidden in the admin interface
- **THEN** from the next change on no photo of this album appears any more

#### Scenario: Current photo deleted
- **WHEN** the photo currently shown is deleted
- **THEN** the frame switches to the next photo immediately

### Requirement: Skip faulty files
If a photo cannot be decoded, the frame SHALL skip it and show the next one. The faulty photo SHALL NOT stop the slideshow. This SHALL also hold for a memory error and for a crash of the decoding process while rendering. Quarantined photos SHALL never be shown.

#### Scenario: Broken file
- **WHEN** the next photo is a damaged JPEG file
- **THEN** the frame shows the photo after it instead and logs the error

#### Scenario: Out of memory while rendering
- **WHEN** rendering the next photo runs out of memory
- **THEN** the frame shows the photo after it instead, and the app keeps running

#### Scenario: Quarantined photo in the order
- **WHEN** the next photo in the order is quarantined
- **THEN** the frame shows the photo after it without trying to render the quarantined one

### Requirement: Display of the pairing QR code
The frame SHALL draw the pairing QR code dark on a light background with a quiet zone, regardless of the photo and theme. While pairing by code is locked or paused, the frame SHALL keep showing the QR code and SHALL name the lockout in place of the code.

#### Scenario: Code locked
- **WHEN** pairing by code is locked after five wrong codes while the hint is visible
- **THEN** the hint shows the QR code and "Code locked" instead of the code

#### Scenario: Code paused
- **WHEN** pairing by code is paused after 20 wrong codes within 24 hours while the hint is visible
- **THEN** the hint shows the QR code and "Code locked" instead of the code

### Requirement: Caption over the photo
The frame SHALL show a caption over the photo with the photo's comment. If switched on in the settings, the comment SHALL be prefixed by the album title, and the place name SHALL follow in a line of its own. A photo with nothing to show SHALL have no caption. The caption SHALL be legible on bright and dark photos alike and SHALL NOT show the capture date.

#### Scenario: Comment only
- **WHEN** a photo with the comment "Grandma's 80th birthday" is shown and album title and place are switched off
- **THEN** the caption shows "Grandma's 80th birthday"

#### Scenario: Comment, album title and place
- **WHEN** a photo in `holiday/2024/Tuscany` with the comment "Grandma's 80th birthday" and a position in Siena is shown, album title and place are switched on, and the frame's language is English
- **THEN** the caption shows "Tuscany · Grandma's 80th birthday" and below it "Siena, Italy"

#### Scenario: Nothing to show
- **WHEN** a photo without comment is shown and album title and place are switched off
- **THEN** no caption is shown

### Requirement: Album title in the caption
The album title SHALL be the last level of the photo's album path, followed by " · " and the comment. A photo without a comment SHALL show the album title alone. A photo without an album SHALL show no album title.

#### Scenario: Album title without comment
- **WHEN** a photo in `holiday/2024/Tuscany` without comment is shown and the album title is switched on
- **THEN** the caption shows "Tuscany"

#### Scenario: Photo without album
- **WHEN** a photo directly in the folder of its source without comment and without position is shown and album title and place are switched on
- **THEN** no caption is shown

### Requirement: Length of the caption
The line with album title and comment SHALL take at most two lines and the place at most one line. Text that does not fit SHALL end with an ellipsis. The caption SHALL take at most 60 % of the screen's width.

#### Scenario: Long comment
- **WHEN** a photo with a comment of 500 characters is shown
- **THEN** the comment takes two lines that end with an ellipsis, and the place line below it stays visible

### Requirement: Corner of the caption
The caption SHALL stand in the corner set for it. Its text SHALL be aligned to the left in the left corners and to the right in the right corners.

#### Scenario: Caption top right
- **WHEN** the caption's corner is set to top right
- **THEN** the caption appears in the top right corner with its lines aligned to the right

### Requirement: Caption and clock in the same corner
If the caption and the switched-on clock share a corner, the clock SHALL stay in the corner and the caption SHALL stand next to it towards the middle of the screen: above the clock in the bottom corners, below it in the top corners. Caption and clock SHALL NOT overlap, in either format and at every clock size.

#### Scenario: Both bottom right
- **WHEN** clock and caption are both set to bottom right
- **THEN** the clock stands in the bottom right corner and the caption directly above it, without overlap

#### Scenario: Large clock in portrait
- **WHEN** the frame runs in `portrait`, the clock is at 300 % and the caption shares its corner with a comment of two lines and a place
- **THEN** clock and caption are fully visible without overlap

#### Scenario: Clock switched off
- **WHEN** the clock is switched off and the caption is set to the clock's corner
- **THEN** the caption stands in the corner itself

### Requirement: Caption and hint
While the hint is shown, the caption SHALL step aside like the clock and SHALL come back when the hint disappears.

#### Scenario: Tap on the frame
- **WHEN** the user taps the frame while a caption is shown
- **THEN** the caption disappears for as long as the hint is shown and appears again afterwards

### Requirement: Caption changes with the photo
The caption SHALL change together with the photo: with a transition it SHALL fade over with the photo, without one it SHALL change at the same moment as the photo. A caption SHALL NOT be shown with a photo it does not belong to.

#### Scenario: Crossfade
- **WHEN** the frame fades from a photo with a caption to one without
- **THEN** the caption fades out during the transition, and at no time is it shown over the new photo alone

### Requirement: Caption changes without a photo change
A changed comment of the photo on screen, changed caption settings and a changed language on the frame SHALL show in the caption within 5 seconds, without the photo changing and without restarting the app.

#### Scenario: Comment edited while the photo is shown
- **WHEN** the user saves a new comment for the photo on screen
- **THEN** the caption shows the new comment within 5 seconds, and the photo is still on screen

#### Scenario: Place switched on
- **WHEN** the place is switched on in the settings while a photo with a position is shown
- **THEN** the caption shows its place within 5 seconds

### Requirement: Slideshow state through the API
A paired client SHALL be able to read the photo on screen, with the same data as in the photo list, whether the slideshow is paused, and whether it rests because the display is off. While no photo is shown, because the library is empty or the slideshow is still starting, the photo SHALL be empty.

#### Scenario: Photo on screen
- **WHEN** a client reads the slideshow while a photo is shown
- **THEN** the answer contains that photo with its ID, comment, section and image URLs, and `paused` and `resting` are false

#### Scenario: Empty library
- **WHEN** a client reads the slideshow of a frame without visible photos
- **THEN** the answer contains no photo

#### Scenario: Display off
- **WHEN** a client reads the slideshow while the display is off
- **THEN** `resting` is true and the answer contains the photo that stays on screen

#### Scenario: Without a token
- **WHEN** a client without a valid token reads the slideshow
- **THEN** the frame answers with 401

### Requirement: Operating the slideshow through the API
A paired client SHALL be able to switch to the next or previous photo and to pause and resume the slideshow, with the same effect as the gestures and the hint on the frame. A photo change SHALL start the interval over. The answer SHALL contain the slideshow state after the command has taken effect.

#### Scenario: Next photo from afar
- **WHEN** a client sends `next` while photos are shown
- **THEN** the frame shows the next photo, the interval starts over, and the answer contains the new photo

#### Scenario: Pause from afar
- **WHEN** a client sends `pause`
- **THEN** the current photo stays until the slideshow is resumed, the answer contains `paused` true, and the hint on the frame offers resume

#### Scenario: Paused on the frame, resumed from afar
- **WHEN** the user paused the slideshow on the frame and a client sends `resume`
- **THEN** the photos change after the interval again

#### Scenario: Unknown command
- **WHEN** a client sends the action `shuffle`
- **THEN** the frame answers with 400 naming the field `action` and the slideshow is unchanged

### Requirement: Operating the slideshow while the display is off
While the display is off, the frame SHALL refuse `next` and `previous` with 409 and the error code `display_off`, and SHALL leave the photo unchanged. `pause` and `resume` SHALL take effect and SHALL determine whether the photos change after the display comes on again.

#### Scenario: Next photo at night
- **WHEN** the display is off by the schedule and a client sends `next`
- **THEN** the frame answers with 409 and `display_off`, and when the display comes on the same photo is shown, as it is without the command

#### Scenario: Pause at night
- **WHEN** the display is off, a client sends `pause` and the display comes on
- **THEN** the paused photo stays on screen

### Requirement: Slideshow API in safe mode
While the frame is in safe mode, reading and operating the slideshow SHALL answer with 503 and the error code `safe_mode`, without waiting for the slideshow.

#### Scenario: Next photo in safe mode
- **WHEN** the frame started in safe mode and a client sends `next`
- **THEN** the frame answers with 503 and `safe_mode` at once

### Requirement: Delay of a command from afar
A photo change sent through the API SHALL appear on screen as fast as a swipe, within two seconds on the reference devices when the next photo is already rendered.

#### Scenario: Next photo on the Frameo
- **WHEN** a client sends `next` to the Frameo while photos are shown
- **THEN** the next photo appears within two seconds

### Requirement: Bounded rendering ahead
The frame SHALL render display sizes ahead of time only for the next 10 photos of the order. A waiting rendering ahead of a photo that has left this window SHALL be dropped before it starts, and so SHALL the download of a missing original for it that no other rendering waits for. While no photo is rendered, the frame SHALL render at most 3 photos on demand one after another and SHALL try the next ones after the interval.

#### Scenario: Cold cache with 5,000 photos
- **WHEN** the slideshow starts with 5,000 visible photos and no rendered display size
- **THEN** after the first photo appears, at most the next 10 photos are rendered ahead of time, and the rest only when they come near

#### Scenario: Window moves on
- **WHEN** renderings ahead of the next 10 photos wait and the user swipes forward several times
- **THEN** the waiting renderings of photos that are no longer among the next 10 do not run

#### Scenario: Server of all photos unreachable
- **WHEN** every visible photo is a remote photo whose original is not stored and its server cannot be reached
- **THEN** the frame tries at most 3 photos in a row, then waits one interval before it tries the next ones, and keeps trying every interval

### Requirement: Rotation of a photo
A photo or video with its own rotation SHALL be shown turned clockwise by it, on top of its EXIF orientation or the rotation stored in the video. Section and fill mode SHALL apply to the turned picture, without distortion and with black borders. The poster of a turned video and the moving video SHALL show the same part.

#### Scenario: Scan on its side
- **WHEN** a landscape photo without EXIF orientation has the rotation 270 and the frame is in `landscape` in the fill mode `fit`
- **THEN** the frame shows it upright as a portrait picture, whole, with black borders on the left and right

#### Scenario: Clip upside down
- **WHEN** a video recorded upside down has the rotation 180
- **THEN** the frame plays it upright, and its poster shows the same part, upright as well

#### Scenario: Turned clip with a section
- **WHEN** a video of 1920×1080 pixels has the rotation 90 and the section x 0.5, y 0.3, zoom 1.5
- **THEN** the frame plays the part of the turned video around that focus point, the same part as its poster

### Requirement: Slide log
The frame SHALL keep a slide log apart from the app log, rotating and of limited size, that holds at least the last 24 hours of slides at a 30-second interval. When a photo or video leaves the screen, the frame SHALL add one entry with the seconds it was on screen, its pass, its position in the pass and the size of the pass, why it left, and its path in its source. A new part of the same photo SHALL NOT end its entry.

#### Scenario: Photo replaced by the timer
- **WHEN** a photo has been on screen for 30 seconds and the timer brings the next one
- **THEN** the slide log has an entry for it with 30 seconds, its pass, its position, the size of the pass, the timer as the reason and its path

#### Scenario: Display off at night
- **WHEN** the display goes off by the schedule while a photo is on screen, and the same photo is shown when it comes on again
- **THEN** the slide log has an entry for the time before the night with the display going off as the reason, and a second entry for the time after it

#### Scenario: Next part of a panorama
- **WHEN** the frame switches to the next part of a photo on screen
- **THEN** the slide log gets no entry until the photo leaves the screen

#### Scenario: App log unchanged
- **WHEN** the frame has shown photos for a week
- **THEN** the app log holds as many of its other entries as it would without the slide log

### Requirement: Passes in the slide log
When a pass of the order begins, the frame SHALL add an entry to the slide log with the number of the pass, the number of photos in it and the order. The passes SHALL be counted from 1 after each start of the app; a pass that begins because the order changed SHALL count as a new pass.

#### Scenario: Second pass
- **WHEN** the first pass of 120 photos with `shuffle` is over and the first photo of the next pass comes on screen
- **THEN** the slide log has an entry that pass 2 begins with 120 photos and the order `shuffle`

#### Scenario: Start of the app
- **WHEN** the app starts and shows its first photo
- **THEN** the slide log has an entry that pass 1 begins

### Requirement: Passed-over photos in the slide log
When the search for the next photo passes over a photo and shows a later one, the frame SHALL add an entry to the slide log for the photo passed over, with its path, its pass and why it was passed over: its display size was not rendered yet, or it was on screen shortly before.

#### Scenario: Display size not ready
- **WHEN** the next photo of the order has no rendered display size and the one after it has
- **THEN** the frame shows the one after it, and the slide log has an entry that the next photo was passed over because it was not rendered

### Requirement: Gap at the start of a pass
With `shuffle` and more than one photo, when a new pass begins after the last photo of a pass, the frame SHALL order the new pass so that every photo comes again at the earliest a minimum gap of slides after its appearance in the previous pass. The gap SHALL be the number of slides that fill 30 minutes at the configured interval, rounded up, at most half the photos of the pass, but at least 2. Every visible photo SHALL still come once per pass.

#### Scenario: Large library
- **WHEN** 156 photos are visible, the order is `shuffle`, the interval is 30 seconds and a pass ends
- **THEN** no photo of the new pass comes within the first 60 slides after its appearance in the previous pass

#### Scenario: Small library
- **WHEN** 10 photos are visible, the order is `shuffle`, the interval is 30 seconds and a pass ends
- **THEN** no photo of the new pass comes within the first 5 slides after its appearance in the previous pass

#### Scenario: Long interval
- **WHEN** 10 photos are visible, the order is `shuffle`, the interval is one hour and a pass ends
- **THEN** the last photo of the pass is not the first of the new pass

#### Scenario: Every photo once per pass
- **WHEN** 156 photos are visible, the order is `shuffle` and a new pass begins
- **THEN** in the 156 changes from its first photo on every photo appears exactly once

### Requirement: Next photo after the photo on screen left the order
When the photo on screen leaves the order and stays on screen until the next change, the photos the frame renders ahead SHALL start with the photo that comes on screen at that change. A rendering waiting for that photo SHALL NOT be dropped because the photo on screen left the order.

#### Scenario: Album hidden while its photo is on screen
- **WHEN** the photo on screen is in an album that is hidden, and the next photo of the order is already rendered
- **THEN** the frame keeps that rendering, and at the next change it shows that photo without passing over it

#### Scenario: Rendering ahead after hiding
- **WHEN** the photo on screen is hidden and the next photo of the order has no rendered display size yet
- **THEN** the frame renders that photo ahead before the next change

### Requirement: New pass after the last photo left the order
When the photo on screen is the last of its pass and leaves the order, and no photo of the pass is left to show, the next photo SHALL be the first of a new pass, as after the last photo of a pass at a normal change: with `shuffle` in a new random order with the gap at the start of a pass. The slide log SHALL count it as a new pass.

#### Scenario: Last photo of a shuffle pass deleted
- **WHEN** 10 photos are visible with `shuffle`, the 10th photo of pass 1 is on screen and is deleted
- **THEN** the next photo is the first of pass 2 in a new random order, and the slide log has an entry that pass 2 begins with 9 photos

#### Scenario: Last photo of a chronological pass hidden
- **WHEN** the order is `chronological`, the newest photo is on screen and it is hidden
- **THEN** at the next change the oldest photo comes on screen, and the slide log has an entry that a new pass begins

#### Scenario: New photo in the same update
- **WHEN** the last photo of a shuffle pass is on screen and is deleted while a new photo is added in the same library update
- **THEN** the new photo comes next, still in the current pass, and the new pass begins after it

### Requirement: New interval at once
When the interval is changed while a photo is on screen and the slideshow runs, the next change SHALL come one new interval after the change, not after the old interval. While paused, while the display is off, and while a video plays past its interval, the change SHALL apply to the next interval.

#### Scenario: From a day to 30 seconds
- **WHEN** the interval is 24 hours, a photo has been on screen for an hour, and the interval is set to 30 seconds
- **THEN** the next photo comes 30 seconds after the change

### Requirement: Hidden photo on screen deleted
When the photo on screen is deleted, the slideshow SHALL move on at once, also when the photo had been hidden before and when the slideshow is paused. While the display is off, this SHALL happen when it goes on.

#### Scenario: Hidden, then deleted
- **WHEN** a client hides the photo on screen, which stays until the next change, and then deletes it
- **THEN** the next photo appears at once

#### Scenario: Paused
- **WHEN** the slideshow is paused and a client hides and then deletes the photo on screen
- **THEN** the next photo appears and the slideshow stays paused

### Requirement: Pause button in the hint
Pressing the pause or resume button in the hint SHALL only pause or resume the slideshow. The hint SHALL stay open, with
the pairing code it shows, until it hides itself, a tap elsewhere closes it or the request for the code ends.

#### Scenario: Pause while a code is shown
- **WHEN** the hint shows a pairing code that a browser asked for and the user presses "Pause"
- **THEN** the slideshow pauses, the button reads "Resume", and the hint with the code stays up

#### Scenario: Tap next to the button
- **WHEN** the hint is open and the user taps the frame outside the button
- **THEN** the hint closes

### Requirement: Change of Android's language
While the language on the frame is `auto`, a change of Android's language SHALL reach the texts on the frame and the
clock's date at once, without restarting the app. With `de` or `en` it SHALL change nothing.

#### Scenario: Language `auto`
- **WHEN** the frame's language is `auto` and Android's language changes from English to German
- **THEN** the hint, the empty state and the clock's date are in German

#### Scenario: Language chosen
- **WHEN** the frame's language is `en` and Android's language changes to German
- **THEN** the texts on the frame stay in English

### Requirement: QR code next to the text of the empty state
In landscape the empty state SHALL show the pairing QR code complete and at its full size next to the text, also on a
screen with few dp; the text SHALL wrap into the remaining width.

#### Scenario: Small landscape screen
- **WHEN** a new frame starts on a landscape screen of 1024 × 600 pixels at 240 dpi (683 × 400 dp)
- **THEN** the QR code is completely on the screen, and the text stands next to it without covering it

### Requirement: Empty state in local-only mode
While local-only mode is on, the empty state SHALL say that the admin interface is reachable only from the frame itself,
and SHALL NOT say that there is no network. It SHALL name the way to add photos that is left: the folder for USB, or
switching the mode off where the frame has no such folder.

#### Scenario: Folder for USB
- **WHEN** a frame without photos is in local-only mode, its network works, and its photo folder is on shared storage
- **THEN** it says that local-only mode is on and names the folder for USB

#### Scenario: No folder for USB
- **WHEN** the same frame keeps its photos in the app's internal storage
- **THEN** it says that local-only mode is on and how to switch it off on the frame

### Requirement: Format the system keeps
When the system keeps the frame's window in the other format than the configured orientation, for example on a large screen, the frame SHALL render photos and posters and lay out videos for the format of the window once the window has kept it for 2 seconds after the frame asked for the orientation. A rotation the system performs within that time SHALL NOT cause an extra rendering.

#### Scenario: Portrait kept in landscape
- **WHEN** the orientation is `portrait` and the system keeps the window in landscape
- **THEN** after 2 seconds the photo on screen is rendered again for landscape and fills the window as a landscape frame does

#### Scenario: Rotation performed by the system
- **WHEN** the orientation is changed to `portrait` and the system turns the window to portrait within a second
- **THEN** the photos are rendered for portrait once, as without this requirement

#### Scenario: Setting changed while the display is stopped
- **WHEN** the window was kept in landscape with `portrait` configured and a client changes the orientation while the display is off
- **THEN** the photos are rendered for the configured orientation until the display reports its window again

### Requirement: New view size during a change
When the size of the slideshow's view changes, for example after the orientation changed, while the next photo is
being prepared for the screen, the display SHALL still show that photo, and the photo on screen SHALL be shown for the
new size. A video SHALL play after its poster as at any change.

#### Scenario: Orientation changes at a change of photo
- **WHEN** the orientation of the frame changes while the next photo is being prepared for the screen
- **THEN** that photo comes on screen, fitted to the new size, and not the photo shown before

#### Scenario: Orientation changes as a video comes
- **WHEN** the orientation of the frame changes while the poster of the next video is being prepared
- **THEN** the poster comes on screen and the video plays after it
