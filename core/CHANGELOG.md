# Changelog

All notable changes to this package are documented here. The format follows
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- `Dock`: the screen's bottom corners, shared by every SDK's floating element. An element claims
  its corner's space from the bottom edge (dp) and rests above what is docked below it, so one
  SDK's launcher no longer covers another's floating card (the web core's dock, for KMP).
- Before the host identifies anyone, an install is someone too: give `Profiles` the product SDK's
  install id and events and consent go to the install's own profile (`/sdk/v1/install/*`, with
  `X-App-Install` on every call); the identify that follows joins the install to the person.
  `sessionStarted()` sends `app_installed` once per install and `app_opened` once per session.

### Fixed

- `Transport.call(build = …)` now runs the caller's `build` (a multipart body, extra headers).
  Before, the bare `build()` inside the request block called Ktor's own `HttpRequestBuilder.build()`.

## [0.1.0] - 2026-11-03

### Added

- `Transport`: HTTP calls that never throw. Each returns `Outcome.Ok` or `Outcome.Err`, with
  `Failure.Offline` (no network, a timeout, a server error) or `Failure.Rejected` (the service's
  error, its `retry_after` kept).
- `KeyValueStore`: `SharedPreferencesStore` on Android, `UserDefaultsStore` on iOS, `PreferencesStore`
  on the JVM and `MemoryStore` for tests.
- `BoundedQueue`: an offline queue bounded by count, age and size, flushed oldest first in batches.
- `Consent` and `Identity`: opt-out and strict consent, and the host app's user id with its
  `userHash`, kept across launches.
- `Profiles`: `identify`, `track` and `setConsent`, queued and sent in order, each call with the
  hash of the user it was made for.
- `installId`, `uuid4`, `osNameAndMajor` and `deviceClass`: the runtime facts an SDK may send.
- Android, iOS (arm64 devices and Apple-silicon simulators) and desktop JVM targets.
