# KMP core

The shared core every Kotlin Multiplatform product SDK depends on (ADR 034 §2): the Kotlin port of
`sdk/flutter/core`. Android, iOS (an XCFramework through SKIE, wrapped by `sdk/ios`) and the desktop
JVM. Published as config/brands.json `sdk_core.maven` (Kotlin package `sdk_core.android`); the names
in this tree are neutral (`example.sdk.core`) and `dist.py` makes the published build (below).

| | |
|---|---|
| `Transport` | Ktor calls that never throw: `Outcome.Ok`, or `Outcome.Err` with `Failure.Offline` (no network, a timeout, a 5xx, an unreadable answer) or `Failure.Rejected` (the service's error envelope, `retry_after` kept). |
| `KeyValueStore` | `SharedPreferencesStore(context, name)` on Android, `UserDefaultsStore(suiteName)` on iOS, `PreferencesStore(path)` on the JVM, `MemoryStore` in tests. |
| `BoundedQueue` | The offline queue: bounded by count, age and size, oldest first, one lock; `flush` sends in batches and stops on "later". |
| `Consent`, `Identity` | The opt-out and strict consent; the host's opaque user id and its `userHash`, kept across launches. |
| `Profiles` | `identify` / `track` / `setConsent` against Profiles `/sdk/v1/*` with `X-App-Key`, queued and sent in order. Each queued call keeps the hash of the user it was made for and goes with it as `X-User-Hash`. |
| `installId`, `uuid4`, `osNameAndMajor`, `deviceClass` | The runtime facts an SDK may send, and nothing a device could be told apart by. |

```kotlin
val store = SharedPreferencesStore(context, "acme.sdk")
val profiles = Profiles(url = "https://profiles.example", key = "pk_live_…",
    identity = Identity(store, prefix = "acme"), store = store, prefix = "acme")
profiles.identify("user-42", userHash = hashFromYourServer)  // hex(HMAC-SHA256(secret, "user-42"))
profiles.track("checkout.done", mapOf("total" to 3))
profiles.flush()
```

`./check.sh` is the gate: ktlint and detekt, every test on the JVM (the wire against
`apps/sites/public-api/profiles.json` included) and on the iOS simulator, the Android build, the
public ABI, the XCFramework, and the made-up-names dist pass.

**Public ABI.** `core/api/` locks it (KGP's `abiValidation`: JVM, Android and the iOS klibs);
`./gradlew :core:checkKotlinAbi` fails on any change, `./gradlew :core:updateKotlinAbi` accepts one.
The dumps come from this neutral tree, so they name `example.sdk.core`.

**Publishing.** `uv run dist.py` stages a copy with the package renamed (sources, imports,
directories, the Android namespace) and the package's files (this README, CHANGELOG.md, the LICENSE
from `scripts/sdk-LICENSE`; it fails without a CHANGELOG heading for `sdk.version`), builds it under
the published coordinate (the POM's developer, id and name, is the repository's owner), publishes every target
into `build/dist/repo` and fails on a source name left in any jar, aar, klib, `.module` or `.pom`.
`--rename core=group:artifact` ships under made-up names (the gate's pass). Maven Central goes through
`com.vanniktech.maven.publish` (the Central Portal: POM, sources and javadoc jars) from the public
mirror's release workflow: `ORG_GRADLE_PROJECT_mavenCentralUsername`/`…Password` and
`ORG_GRADLE_PROJECT_signingInMemoryKey`/`…KeyPassword` in its env, then
`./gradlew publishToMavenCentral` in the staged project; without a key the publications are unsigned.
