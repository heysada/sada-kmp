# Changelog

All notable changes to this package are documented here. The format follows
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and the package follows
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- The floating launcher (Android and iOS) claims its bottom corner in the core's shared `Dock`, so
  another SDK's floating card rests above it instead of under it.
- `OpenWith(words = …)`: the app's codes (the topic, each attribute's key, coded values) as the
  user reads them. The details listed under the form read "Payment failed · Reason: Card
  declined", never the raw keys; a code with no words is written out ("error code").

### Changed

- Android and iOS: the screenshot prompt shows at the top (under the status bar) for 10 seconds,
  clear of the system's own screenshot preview at the bottom. `setDarkMode(dark)`: the messenger
  follows the app's light or dark (null: the system's) while open.

### Added

- `AppSupportOptions.invocations`: a shake (`SensorManager`, CoreMotion), a prompt after the user
  takes a screenshot (Android 14+ `ScreenCaptureCallback`, iOS
  `userDidTakeScreenshotNotification`), and a draggable floating launcher that snaps to a side
  edge with the unread badge. Each is off by default.
- `open`/`openContact` take a `topic`, `attributes` and a prefilled `message`. `TicketIn` carries
  `attributes`.
- `AppSupport.showLauncher`/`hideLauncher` (`SanadApple` on iOS), `ShakeDetector`,
  `snapLauncher`, `FloatingLauncher` and `ScreenshotPrompt`.
- The manifest declares `DETECT_SCREEN_CAPTURE` (a normal permission; remove it with
  `tools:node="remove"` if the prompt stays off).

## [0.1.0] - 2026-11-03

### Added

- The messenger for Android and iOS (Kotlin Multiplatform), as Compose screens drawn from the
  app's design: a home with the team's welcome, avatars and reply time; the user's conversations,
  live (server-sent events, resumed with `Last-Event-ID`); a thread with images both ways, the
  team's typing and "Seen"; the help center (collections, search, article); and the contact form
  with the consented screenshot, which starts a conversation.
- A launcher (`SupportLauncher` on Android) with the unread badge, and `unread()` for a host's own.
- `open`, `openContact`, `openConversation(id)` and `openArticle(id)`; for Swift, `SanadApple`.
- It stands on the shared KMP core: its transport, offline queue, store and install id.

### Changed

- Replaces the Android-only in-app support library. `AppSupport.configure/open/mask/close`,
  `AppSupportOptions` and `Modifier.supportMask()` keep their names; the package is
  `example.sanad.sdk` in source (renamed at dist), and `open` now shows the messenger's home (the
  contact form is one tap away, or `openContact`). Messages queued by the earlier library are kept.
