## ADDED Requirements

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
