# Changelog

All notable changes to this library are documented here. The format follows
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-11-03

### Added

- Error and crash reporting for Android and the JVM over the official Sentry Java SDK and the app's
  Sentry DSN: uncaught exceptions, ANRs, native (NDK) crashes, breadcrumbs, release health, and
  user feedback.
- Consent and opt-out that hold across launches. In strict mode the SDK isn't started before
  `grant()`.
- A demo app for the phone check: a crash and an ANR from a minified release build.
