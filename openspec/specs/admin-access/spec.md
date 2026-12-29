# admin-access Specification

## Purpose
Defines who may manage the frame over the network. A client is paired with a code that the frame shows on its display. After that it identifies itself with a token. A "local only" mode shuts the network out completely.

## Requirements

### Requirement: Reachability on the LAN
The frame's server SHALL be reachable on the local network on a fixed port (default 8080) as long as local-only mode is off. The address SHALL be readable on the frame. The address shown SHALL be one that a browser on the local network can reach; an address of a mobile data connection SHALL NOT be shown.

#### Scenario: Show address
- **WHEN** the user taps the frame
- **THEN** the hint shows the address of the admin interface, e.g. `http://192.168.100.215:8080/`

#### Scenario: Wi-Fi and mobile data
- **GIVEN** the device is connected to Wi-Fi and also has a mobile data connection
- **WHEN** the frame shows the address of the admin interface
- **THEN** it is the Wi-Fi address and a browser on the same network opens the admin interface with it

#### Scenario: Mobile data only
- **GIVEN** the device has a mobile data connection but no Wi-Fi and no Ethernet
- **WHEN** the frame shows the hint or the empty state
- **THEN** it says that there is no network instead of an address

#### Scenario: Wi-Fi returns
- **GIVEN** the device was on mobile data only
- **WHEN** Wi-Fi connects
- **THEN** the frame shows the Wi-Fi address without a restart

### Requirement: Protected endpoints
All endpoints that read or change photos or settings SHALL require a valid token. Without a valid token they SHALL answer with 401. Only the frame's info, pairing (including the request to show a code on the frame) and the static files of the admin interface SHALL be freely accessible. Image requests MAY carry a server-issued signature instead of the token, valid for that one photo or that one trash entry only, for at most two hours, and only while the device it was issued to stays paired.

#### Scenario: Without token
- **WHEN** a client without a token fetches the photo list
- **THEN** the API answers with 401

#### Scenario: With token
- **WHEN** a paired client fetches the photo list with its token
- **THEN** the API answers with 200

#### Scenario: Signed image URL
- **WHEN** a browser fetches an image URL from the photo list without a token
- **THEN** the API serves the image as long as the signature is valid

#### Scenario: Signature reused for another photo
- **WHEN** a client attaches the signature of one photo to the URL of another photo
- **THEN** the API answers with 401

#### Scenario: Signature after the device was removed
- **WHEN** a device is removed under "Paired devices" and one of its image URLs is fetched again within the two hours
- **THEN** the API answers with 401

#### Scenario: Signed thumbnail of a trash entry
- **WHEN** a browser fetches the thumbnail URL of a trash entry without a token, and later the same signature with the ID of another trash entry
- **THEN** the API serves the first while the signature is valid and answers the second with 401

### Requirement: Pairing by code
A client SHALL be able to pair by entering a code that the frame shows. The code SHALL have six digits, be valid for 5 minutes and be usable only once. After successful pairing the client SHALL receive a token. If a code expires while the frame is showing it, the frame SHALL replace it together with the QR code by new ones.

#### Scenario: Successful pairing
- **WHEN** the user chooses "Pair" in the admin interface and enters the code shown on the frame
- **THEN** the browser receives a token and afterwards has access to photos and settings

#### Scenario: Code expired
- **WHEN** a code is entered after more than 5 minutes
- **THEN** pairing is rejected and the frame shows a new code on request

### Requirement: Device name when pairing
A paired client SHALL appear in the list of paired devices under a device name. The client provides the name; failing that, the name SHALL be derived from the user agent.

#### Scenario: Name from client
- **WHEN** a client pairs with the device name "Laptop"
- **THEN** it appears in the list of paired devices as "Laptop"

#### Scenario: Name from user agent
- **WHEN** a client pairs without a device name
- **THEN** it appears in the list with a name derived from the user agent, e.g. "Firefox on Android"

### Requirement: Request code on the frame
A client without a token SHALL be able to ask the frame to show a valid code and QR code. The API response SHALL contain neither the code nor the secret. While pairing by code is locked or paused, the request SHALL succeed and the frame SHALL show the QR code without a code.

#### Scenario: Request code on the frame
- **WHEN** the user chooses "Show code on frame" in the pairing dialog
- **THEN** the frame shows a valid code and QR code for 5 minutes, and the API response contains neither

#### Scenario: Request during the lockout
- **WHEN** pairing by code is locked and the user chooses "Show code on frame"
- **THEN** the API answers with 204 and the frame shows the QR code and a note that the code is locked

#### Scenario: Request while the display is off
- **WHEN** the display is off and the user chooses "Show code on frame"
- **THEN** the API answers with 204, and a code appears only once the display is on and shows the hint

### Requirement: Brute-force protection
After 5 wrong codes the frame SHALL discard the current code and reject further pairing attempts by code, for 60 seconds at the first lockout and twice as long at each further one, at most 1 hour. A successful pairing or resetting all pairings on the frame SHALL return the lockout to 60 seconds. Wrong secrets from QR codes or invitations SHALL NOT count as failed attempts. The lockout SHALL NOT prevent pairing by QR code or by invitation.

#### Scenario: Too many failed attempts
- **WHEN** a wrong code is entered five times
- **THEN** pairing by code answers with 429 for 60 seconds and a new code applies afterwards

#### Scenario: Growing lockout
- **WHEN** after the first lockout another five wrong codes are entered, and again after that one
- **THEN** pairing by code is locked for 120 and then 240 seconds, and no lockout lasts longer than 1 hour

#### Scenario: Lockout back to 60 seconds
- **WHEN** a device pairs after a lockout of 240 seconds and later five wrong codes are entered
- **THEN** pairing by code is locked for 60 seconds

#### Scenario: QR code during the lockout
- **WHEN** pairing by code is locked and the user scans the QR code on the frame
- **THEN** the phone is paired

#### Scenario: Wrong secrets
- **WHEN** a client sends a wrong secret ten times
- **THEN** the API answers with 401 each time, and the code on the frame stays valid

### Requirement: Manage tokens
A paired client SHALL be able to see the list of paired devices and revoke individual pairings. A revoked token SHALL become invalid immediately. Tokens SHALL be stored on the frame only as a hash. A revocation SHALL stay effective across a restart even when the storage is full; if the list of paired devices cannot be written at all, no pairing SHALL be valid after the restart.

#### Scenario: Revoke pairing
- **WHEN** the user revokes the pairing of their old laptop
- **THEN** the old laptop receives 401 on its next request

#### Scenario: Revoke with full storage
- **WHEN** the user revokes a pairing while the storage is full, and the frame restarts afterwards
- **THEN** the revoked device still receives 401, and either the other devices keep working or every device has to pair again

### Requirement: Reset all pairings on the frame
On the frame itself there SHALL be a way to revoke all pairings without needing a paired client. The action SHALL be confirmed. A write error SHALL NOT end the app: the frame SHALL show a new pairing code in any case, and the reset SHALL hold across a restart.

#### Scenario: Access lost
- **WHEN** the user chooses "Revoke all pairings" on the frame and confirms
- **THEN** all tokens, all issued image signatures and all open invitations are invalid, and the frame shows a new pairing code and QR code

#### Scenario: Reset with full storage
- **WHEN** the user unpairs all devices while the storage is full, and the frame restarts afterwards
- **THEN** the app did not crash, and no earlier token or image signature is valid after the restart

### Requirement: Local-only mode
While local-only mode is on, the server SHALL NOT be reachable over the network, only from the device itself. The mode SHALL be stored durably and SHALL be switchable on or off ONLY on the frame itself, not through the API. This way nobody can lock themselves out from the browser. If the stored settings exist but cannot be read, local-only mode SHALL be on, even if the other settings come from the copy of the last start.

#### Scenario: Local-only on
- **WHEN** local-only mode is switched on
- **THEN** the port is not reachable from the LAN and the slideshow keeps running

#### Scenario: Turn off on the frame
- **WHEN** the user turns local-only mode off on the frame
- **THEN** the admin interface is reachable from the LAN again

#### Scenario: Via the API
- **WHEN** a paired client tries to set local-only mode through the settings
- **THEN** the API answers with 400 and the mode stays unchanged

#### Scenario: Damaged settings file
- **WHEN** the frame starts and its settings file exists but cannot be read
- **THEN** local-only mode is on, the frame shows this, and it stays on until it is turned off on the frame

### Requirement: Security headers
All responses SHALL set headers that prevent embedding in foreign pages and MIME sniffing. Mutating requests from foreign origins SHALL be rejected.

#### Scenario: Foreign page
- **WHEN** a page on another origin sends a mutating request to the frame from a browser
- **THEN** the server rejects it with 403

### Requirement: Pairing by QR code
Wherever the frame shows a pairing code, it SHALL also show a QR code. The QR code SHALL contain the address of the admin interface and a secret of at least 128 bits that the browser does not send to the server when it opens the address. The secret SHALL be valid as long as the matching code and usable only once. Redeeming either the code or the secret SHALL invalidate both.

#### Scenario: Scan with the phone
- **WHEN** the user scans the QR code on the frame with the camera app of their phone and opens the link
- **THEN** the browser is paired without any further input and shows the photos

#### Scenario: QR code used twice
- **WHEN** a second phone scans the same QR code after the first one was paired
- **THEN** pairing is rejected and the frame shows a new QR code on request

#### Scenario: Code after a scan
- **WHEN** a phone was paired by QR code and somebody then enters the code shown next to it
- **THEN** pairing is rejected

### Requirement: Pairing by invitation
A paired client SHALL be able to create an invitation that pairs one further device without access to the frame. The invitation SHALL be available as a link and as a QR code, be valid for 5 minutes and be usable only once. At most one invitation per device SHALL be open; a new one SHALL replace the previous one.

#### Scenario: Invite a second phone
- **WHEN** the user chooses "Invite device" on their paired phone and a second phone scans the QR code shown
- **THEN** the second phone is paired without anybody having been at the frame

#### Scenario: New invitation replaces the old one
- **WHEN** the user creates an invitation twice in a row
- **THEN** only the second one is valid

### Requirement: Invitation address
The invitation link SHALL use the address through which the inviting device reaches the frame, so that both devices use the same origin. If that address cannot be determined, the link SHALL use the address the frame shows. If the frame knows no address either, creating the invitation SHALL fail with 503 `no_address`.

#### Scenario: Same origin
- **WHEN** a device that reaches the frame at `http://192.168.100.215:8080/` creates an invitation
- **THEN** the invitation link starts with `http://192.168.100.215:8080/`

#### Scenario: No address known
- **WHEN** a request without `Host` creates an invitation while the frame has no network address
- **THEN** the API answers 503 `no_address`

### Requirement: Invitation ends with the inviting device
When the pairing of the inviting device is revoked, its open invitation SHALL become invalid immediately.

#### Scenario: Inviting device revoked
- **WHEN** a device has an open invitation and its pairing is revoked
- **THEN** redeeming the invitation is rejected with 401

### Requirement: Rename paired devices
A paired client SHALL be able to rename any paired device. The name SHALL have 1 to 64 characters and SHALL survive a restart of the frame.

#### Scenario: Rename
- **WHEN** the user renames the device "Safari on iPhone" to "Anna's iPhone"
- **THEN** the list of paired devices shows the new name on all clients, also after the frame restarts

### Requirement: Device names without control characters
When a device pairs or is renamed, control characters in its name SHALL become a space before the name is trimmed and its length is handled as today: pairing shortens it to 64 characters and uses the browser's name for an empty one, renaming accepts 1 to 64 characters.

#### Scenario: Name with a carriage return
- **WHEN** a device pairs with the name "Tablet\rX"
- **THEN** the list of paired devices shows the name "Tablet X"

#### Scenario: Pairing with only control characters
- **WHEN** a device pairs with a name that consists only of control characters
- **THEN** it is paired under the name derived from its browser

#### Scenario: Rename to only control characters
- **WHEN** a paired device is renamed to a name that consists only of control characters
- **THEN** the API answers with 400 and the name is unchanged

### Requirement: Host check against DNS rebinding
The frame SHALL answer a request only if its `Host` is an IP literal, `localhost`, a single-label name, or a name under `.local`, `.home.arpa`, `.localdomain`, `.intranet`, `.internal`, `.private`, `.corp`, `.home`, `.lan` or `.fritz.box`, with or without port. Any other host SHALL get 421 `misdirected_host`, for the API and the web UI alike, without resolving the name. A request without `Host` SHALL stay allowed.

#### Scenario: Rebinding page
- **WHEN** a website on `rebind.example` resolves its own name to the frame's address and its page fetches `/api/v1/info` or posts to `/api/v1/pairing/code`
- **THEN** the frame answers 421 and neither returns its info nor shows a code

#### Scenario: Local names
- **WHEN** a browser opens the frame as `http://192.168.100.215:8080/`, `http://frame.local:8080/`, `http://frame.fritz.box:8080/` or `http://[fe80::1]:8080/`
- **THEN** the frame serves the web UI and the API as before

#### Scenario: Look-alike names
- **WHEN** a request carries the host `evil.com.local.evil.com` or `1.2.3.4.evil.com`
- **THEN** the frame answers 421

### Requirement: Limits for connections and request times
The frame SHALL hold at most 48 connections at once and at most 16 from one address; when full, it SHALL close an idle kept-alive connection before refusing a new one. A request's headers SHALL be complete within 10 seconds of its first byte, else the frame SHALL close the connection. A JSON body SHALL arrive within 10 seconds, else the frame SHALL answer 408 `request_timeout` and close the connection.

#### Scenario: Flood from one device
- **WHEN** one device on the LAN opens 200 connections and sends their requests byte by byte
- **THEN** another device still uses the web UI, the slideshow keeps running and the app does not restart
- **AND** the other device gets its answers within a second, unless the frame's network stack accepts fewer connections per second than the flood opens; then within seconds

#### Scenario: Slow body
- **WHEN** a client announces a JSON body for `POST /api/v1/pairing` and sends it slower than the deadline
- **THEN** the frame answers 408 `request_timeout` after 10 seconds, without an error in the log

#### Scenario: Many idle connections
- **WHEN** a browser keeps 16 idle connections to the frame open and sends one more request
- **THEN** the frame answers that request

### Requirement: Size of request bodies without token
The body of `POST /pairing` SHALL be limited to 4 KiB; a larger body SHALL get 413. A slow body of an endpoint without token SHALL NOT hold one of the frame's request handlers while it arrives.

#### Scenario: Oversized pairing body
- **WHEN** a client posts a 10 KiB body to `/api/v1/pairing`
- **THEN** the frame answers 413

#### Scenario: Slow bodies and handlers
- **WHEN** ten clients send their pairing bodies slowly at the same time
- **THEN** `GET /api/v1/info` and the web UI answer within a second meanwhile

### Requirement: Code only while shown on the frame
The frame SHALL create a pairing code only while it visibly shows the pairing hint or the empty state and its display is on, not during a dark wake, and not while local-only mode is on, in which neither of them shows a code. A request to show a code while the display is off SHALL create none until then. A code once shown SHALL stay valid for its 5 minutes, also after the hint was hidden.

#### Scenario: Display off
- **WHEN** the display is off by the schedule and a client posts to `/api/v1/pairing/code`
- **THEN** the API answers 204, the display stays dark and no code exists that a client could guess

#### Scenario: Code entered after the hint was hidden
- **WHEN** the frame showed a code and its hint was hidden again a minute later
- **THEN** entering that code within its 5 minutes pairs the device

#### Scenario: Local-only mode
- **WHEN** local-only mode is on, no device is paired, and the frame shows the empty state or the hint
- **THEN** neither shows a code or QR code, and the frame creates no new pairing code while the mode stays on

### Requirement: Daily budget for pairing by code
After 20 wrong codes within 24 hours the frame SHALL pause pairing by code until the oldest of these attempts is 24 hours old, a device pairs, or all pairings are reset on the frame. Meanwhile `POST /pairing` with a code SHALL answer 429 `code_paused` with `Retry-After`. Pairing by QR code and by invitation SHALL keep working.

#### Scenario: Budget used up
- **WHEN** wrong codes were entered 20 times within 24 hours and a client sends another code
- **THEN** the API answers 429 `code_paused` with `Retry-After`, and the frame shows the QR code without a code

#### Scenario: QR code while paused
- **WHEN** pairing by code is paused and the user scans the QR code on the frame
- **THEN** the phone is paired, and pairing by code works again afterwards

### Requirement: Pairing deadlines independent of the wall clock
The validity of code, secret and invitation, the lockout, the daily budget and the window of a request to show a code SHALL run on time that does not jump with the device's clock. Times the API reports, such as an invitation's `expiresAt` and `Retry-After`, SHALL be the current time plus the time left.

#### Scenario: Clock set back
- **WHEN** pairing by code is locked and the device's clock is set back by a day
- **THEN** the lockout still ends after its remaining seconds

#### Scenario: Clock set forward
- **WHEN** an invitation was created and the device's clock jumps a day ahead
- **THEN** the invitation stays valid for the rest of its 5 minutes

### Requirement: Malformed JSON bodies
A JSON body nested deeper than 64 levels, or one that is not valid JSON, SHALL get 400 `invalid_json` without an error entry in the log. Error messages for invalid bodies SHALL name at most the position of the error or the missing fields; they SHALL NOT repeat the input or name internal classes.

#### Scenario: Deep nesting
- **WHEN** a paired client sends 100,000 opening brackets to an endpoint that takes JSON
- **THEN** the API answers 400 `invalid_json` and the log has no error entry

#### Scenario: Broken JSON
- **WHEN** a client sends a body that is not valid JSON
- **THEN** the message names the position of the error and does not contain the body

### Requirement: Query parameters of each request
The frame SHALL handle every request with only the query parameters of its own request line. A request without a query string SHALL be handled as having no query parameters, also when it follows another request on the same kept-alive connection.

#### Scenario: Request without a query after one with a query
- **WHEN** a client sends `GET /api/v1/photos?visible=true` and then `GET /api/v1/photos` on the same kept-alive connection
- **THEN** the second answer lists the same photos as `GET /api/v1/photos` on a new connection

#### Scenario: Request with another query
- **WHEN** a client sends a request with one query string and then a request with another on the same connection
- **THEN** the second request is handled with only its own query parameters

### Requirement: Connections only on local addresses
The frame SHALL answer only connections that arrive on loopback or on an address of the device's Wi-Fi, Ethernet, hotspot, tethering or VPN connection, IPv4 or IPv6. It SHALL close a connection that arrives on a mobile data address without an answer. An address that appears after a network change SHALL be accepted without a restart of the app.

#### Scenario: Mobile data
- **GIVEN** the device has a mobile data connection
- **WHEN** a client connects to the frame's port on the mobile data address
- **THEN** the frame closes the connection without an answer, and the slideshow and the admin interface on Wi-Fi keep working

#### Scenario: VPN
- **GIVEN** local-only mode is off and the device is connected to a VPN, for example Tailscale or WireGuard
- **WHEN** a browser opens the frame's VPN address
- **THEN** the admin interface answers as it does on the LAN

#### Scenario: Wi-Fi off and on
- **WHEN** Wi-Fi drops and connects again, possibly with a new address
- **THEN** a browser on the LAN opens the admin interface on the new address without a restart of the app

#### Scenario: From the device itself
- **WHEN** a client on the device connects to `127.0.0.1`, for example through `adb forward`
- **THEN** the frame answers, with local-only mode on or off

#### Scenario: IPv6 on the LAN
- **GIVEN** local-only mode is off
- **WHEN** a client on the LAN connects to an IPv6 address of the frame's Wi-Fi connection
- **THEN** the admin interface answers

### Requirement: Log of device management
The frame SHALL write one info line to its log for each pairing, and for each renaming, revocation and invitation made through the API. The line SHALL name the device that acted by its ID and, where there is one, the device affected by its ID and name. It SHALL NOT contain a token, a pairing secret or an invitation link.

#### Scenario: Revoked by another device
- **WHEN** a paired phone revokes the pairing of a laptop
- **THEN** the log has a line with the phone's ID, the laptop's ID and the laptop's name

#### Scenario: Paired by invitation
- **WHEN** a device pairs with an invitation that a phone created
- **THEN** the log has a line with the new device's ID and name and the phone's ID, and none of the lines about this invitation contains its link or secret

#### Scenario: Renamed
- **WHEN** a paired device renames another device
- **THEN** the log has a line with both IDs and the new name

### Requirement: Equal rights of paired devices
Every paired device SHALL have the same rights through the API, whether it paired with the code, the QR code or an invitation, including renaming, revoking and inviting other devices. Beyond what no device may do through the API, such as local-only mode, the only guards SHALL be the trash for deleted local photos and the login needed to widen the folder of an account (`remote-sources`). "Unpair all devices" on the frame SHALL stay the remedy against a hostile paired device.

#### Scenario: Invited device revokes another one
- **WHEN** a device paired by invitation revokes the pairing of the device that invited it
- **THEN** the revoked device receives 401 on its next request, and the log names both devices

#### Scenario: A hostile device keeps revoking
- **WHEN** a paired device revokes every new pairing as soon as it appears
- **THEN** "Unpair all devices" on the frame invalidates its token as well, and the next pairing stays

### Requirement: Origin of a pairing
Each pairing SHALL record whether it was made with the code shown on the frame, with the frame's QR code or with an invitation, and for an invitation the ID of the inviting device, also after that device is revoked. The list of paired devices SHALL give both. A pairing made before this was recorded, or with a value this version does not know, SHALL be listed without an origin, and the list of paired devices SHALL stay readable.

#### Scenario: Paired with the code
- **WHEN** a device pairs with the code shown on the frame
- **THEN** the list of paired devices gives the origin "code" and no inviting device for it, also after a restart

#### Scenario: Paired by invitation
- **WHEN** a phone creates an invitation and a tablet redeems it, and the phone is revoked later
- **THEN** the list gives the tablet the origin "invitation" and the phone's ID as the inviting device

#### Scenario: Pairing from before the update
- **WHEN** the frame is updated with devices that paired before
- **THEN** they stay paired and are listed without an origin

#### Scenario: Origin from a newer version
- **WHEN** the stored list of paired devices holds an origin value that this version does not know
- **THEN** every device stays paired, and that device is listed without an origin

### Requirement: Signed video URLs
The video of an item SHALL accept the item's image signature instead of the token, with the same limits as an image
request: for that one item only, for at most two hours, and only while the device it was issued to stays paired.

#### Scenario: Signed video URL
- **WHEN** a browser fetches the video URL of a video from the photo list without a token
- **THEN** the API serves the video as long as the signature is valid

#### Scenario: Signature of another item
- **WHEN** a client attaches the signature of one video to the video URL of another video
- **THEN** the API answers with 401

### Requirement: Method not allowed on a known path
A request whose path matches an endpoint of the API SHALL be answered by that endpoint's methods only. If the most specific matching path does not have the request's method, the frame SHALL answer 405 `method_not_allowed` with an `Allow` header naming its methods, and SHALL NOT fall back to a less specific path.

#### Scenario: Login path with GET
- **WHEN** a client sends `GET /api/v1/sources/login`
- **THEN** the frame answers 405 with `Allow: POST`

### Requirement: Device name from the browser
When a device pairs without a name, the name the frame derives from its User-Agent SHALL go through the same filter as a given name: control characters become a space and end the name. Shortening a device name SHALL NOT split a character outside the Basic Multilingual Plane.

#### Scenario: User-Agent with a control character
- **WHEN** a device without a name pairs with a User-Agent whose product name contains a control character
- **THEN** the list of paired devices shows the product name up to that character, without control characters

#### Scenario: Emoji at the limit
- **WHEN** a device pairs with a name whose 64th UTF-16 unit is the first half of an emoji
- **THEN** it is paired under the first 63 units, without half a character

### Requirement: Body deadline after waiting for the frame
The 10 seconds within which a JSON body over 64 KiB SHALL arrive SHALL start when the frame begins to read it, not while the request waits for the frame to serve it.

#### Scenario: Large body while the frame is busy
- **WHEN** every request slot of the frame is busy for 15 seconds and a client sends a JSON body of 100 KiB at once
- **THEN** the frame serves the request once a slot is free, without 408

### Requirement: Late connections of a stopped server
When the server stops, for example to bind anew after a network change, it SHALL close every connection, also one that it accepted while it was stopping. A stopped server SHALL NOT answer any more requests.

#### Scenario: Connection accepted while the server stops
- **WHEN** a client's connection is accepted at the moment the server stops, and the server then starts anew
- **THEN** that connection is closed, and the client's next request reaches the new server

### Requirement: Request bodies without a length
A request with a `Transfer-Encoding` header SHALL get 411 `length_required`, and the frame SHALL close the connection after the answer. The bytes of its body SHALL NOT be taken as another request.

#### Scenario: Chunked upload
- **WHEN** a paired client sends a photo to `POST /api/v1/photos` with `Transfer-Encoding: chunked`
- **THEN** the frame answers 411 `length_required`, stores nothing and closes the connection

#### Scenario: Chunked JSON
- **WHEN** a client sends the JSON of `POST /api/v1/pairing` with `Transfer-Encoding: chunked`
- **THEN** the frame answers 411 `length_required` and does not count a failed pairing attempt

### Requirement: Malformed percent signs
A request whose path or query contains a percent sign that does not begin a valid escape SHALL get 400 `bad_request` with the security headers of every answer.

#### Scenario: Broken query
- **WHEN** a client requests `/api/v1/info?x=%zz`
- **THEN** the frame answers 400 `bad_request` without an error entry in the log

### Requirement: Requested code in an open hint
While a client's request to show a code holds, a hint that is open or that a tap opens SHALL stay up until the request
ends, and SHALL NOT hide itself after a few seconds. A tap SHALL still close it.

#### Scenario: Hint already open
- **WHEN** a tap opened the hint and the user chooses "Show code on frame" in a browser before the hint hides itself
- **THEN** the hint with the code stays up as long as after a request with the hint closed

#### Scenario: Hint opened again
- **WHEN** the user closes the hint of such a request with a tap and opens it again with another tap
- **THEN** the hint stays up until the request ends
