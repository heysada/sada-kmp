# Changelog

All notable changes to this package are documented here. The format follows
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and the package follows
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Changed

- The scoped reference editor is called Skills in English and Arabic. Public knowledge
  symbols and the v1 reference transport remain supported for 0.1.x clients.

### Added

- `Rafiq.init(appKey =, userToken =, appId =, guestStore =)`: the SDK starts its own session from
  the app's publishable key, as the device's guest or the signed-in person.
- Thumbs up and down under each answer (`ChatSession.rate`, `ChatState.rated`).

## [0.1.0] - 2026-11-03

### Added

- The assistant for Android and iOS (Kotlin Multiplatform): chats, AI knowledge and settings, as
  Compose screens drawn from the app's design, and `ChatSession` for a host's own screens.
- Client tools (`clientTools`), declared with every message to the AI and run on the device; a
  client connection's calls made with the host's own session (`ClientCaller`).
- For Swift: `rafiqForApple`, the screens as view controllers, `ChatSession.watch`.
