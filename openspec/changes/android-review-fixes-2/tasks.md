# Tasks

One implementation pull request, titled `fix: …`. It touches only `:android`: no contract, no `:core`, no web UI.

## 1. Hint

- [x] 1.1 A requested code keeps an open hint up, and a tap opens the hint without auto-hide while a request holds (design
  decision 1). Verify: `PairingOnDisplayTest` "A requested code stays in a hint that a tap opened" and "A hint opened
  again during a request stays up".
- [x] 1.2 A tap inside the pause button does not toggle the hint (design decision 2). Verify: `PairingOnDisplayTest`
  "Pause keeps the hint, a tap next to it closes it".

## 2. Language

- [x] 2.1 `applyLanguage`, called for a new setting and for a new system language with `auto` (design decision 3). Verify:
  `LanguageOnDisplayTest` for both scenarios of "Change of Android's language".

## 3. Empty state

- [x] 3.1 The QR code is measured before the text in landscape (design decision 5). Verify: `EmptyStateOnDisplayTest` on a
  small and on a large landscape screen and in portrait.
- [x] 3.2 Texts for local-only mode in both languages, chosen before "port taken" (design decision 6). Verify:
  `EmptyStateOnDisplayTest` for both scenarios of "Empty state in local-only mode".

## 4. Platform

- [x] 4.1 `NetInterface` and the guarded check (design decision 4). Verify: `AndroidAddressesTest` "An interface that
  disappears is left out", with and without a network that Android describes.
- [x] 4.2 The neutral text of the notification in both languages (design decision 7). Verify: `ServiceNotificationTest`
  "The text claims no address".
- [x] 4.3 `data_extraction_rules.xml` and the manifest attribute (design decision 8). Verify: `ManifestTest` "All app data
  is excluded from backups and transfers" checks both sections for every domain.

## 5. Checks

- [x] 5.1 `./gradlew check` is green, and `openspec validate android-review-fixes-2` ends with exit 0 and without warnings.
