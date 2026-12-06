# Changelog

All notable changes to this package are documented here. The format follows
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/), and the package follows
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

- A floating card resting at the bottom sits above whatever another SDK docked in its corner (a
  support launcher) and moves back when it goes (the core's shared `Dock`).
- The app's own lifecycle goes to Profiles when its URL and key are set: `app_installed` once per
  install and `app_opened` per session, before sign-in too (`trackAppLifecycle`, on by default).
  Journeys start on them, and the dormant ones read when the person last opened the app.
- A push token is registered before sign-in (no external id), so journeys reach the install, and
  again for the person once they are identified.
- `Nida.setLanguage(language)`: the app switches its language and the placements are decided again
  in it (only when that changes the variant asked). Light or dark is each composable's `mode`.
- `Nida.setOverlaysShown(shown)`: the app hides the floating button and the toast over its own full-screen moments,
  and shows them again after. They never show over the SDK's own popups, splash or stories viewer.
- `StoriesRow(placement)`: a list placement's stories as a row of rings, unseen ones first, seen ones grey
  (kept on the device per user), RTL aware, in the design's `stories_row` look. A ring opens a
  viewer that goes story to story: progress bars, auto-advance (a video page for its length), tap
  to move, hold to pause, a swipe to the next story and a swipe down to close. A story's impression
  is reported when it opens. `MessageBanner` on a stories placement draws the row.
- The engine reads every message a decision serves (`messages`), each with its own test mark.

### Changed

- A message's picture is its variant's `media` (a picture, or a short video with its poster):
  `image_url` is no longer read. A video and its poster are fetched ahead, and a story ring falls
  back to the media's picture.

### Fixed

- Telling the SDK the same again (a relaunch's identify with the same attributes, consent given
  again) no longer spends a decide: a few quick relaunches used up the service's decide budget for
  the install, and no messages came for minutes.
- A picture set `expandable: false` (a story's page) no longer takes the tap from what holds it:
  the stories pager's sides moved nothing on Android and iOS.

- A lucky-draw wheel with an odd number of prizes no longer shows two neighbouring slices in the
  same colour (the last touched the first): an odd count's last slice takes a third colour.
- A cropped picture with a height and no width (a story's page, a header) fills the width it is
  given: a tall picture stood narrow at one side, a wide one only seemed to fill.

## [0.1.0] - 2026-11-04

### Added

- `Nida.configure` and `identify`: one decision per session for every placement the app shows,
  on the shared KMP core.
- `MessageBanner` where a banner placement sits (a stories banner as a ring), and `NidaScope`
  around the app's content for what shows over it: a popup by its `presentation` (centre,
  bottom sheet, full page) and close rules, a splash with its skip after its time and its own
  close, a story, a draggable floating button and a toast.
- A format's own button claims, plays or checks in through the service and swaps in the view the
  service sends back; `Nida.act` for an app that draws its own.
- `Nida.event` and `screen` triggers, `setPushToken` and `clearPushToken` (FCM or APNs), and
  reports queued on the device with page views and conversions.
