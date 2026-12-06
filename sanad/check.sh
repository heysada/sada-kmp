#!/usr/bin/env bash
# The local gate: warnings are errors everywhere. Formatting (ktlint through Spotless) and static
# analysis (detekt); every test on the JVM (the wire against sanad-support's openapi.json, the live
# stream, the messenger's state, the contact form's design) and the core's tests on the iOS
# simulator; the Android library and the example host (with Android lint); and on macOS the iOS
# framework the Swift package (sdk/sanad/ios) wraps. scripts/check-projects.sh re-runs it when
# sanad-support, the KMP core or the Compose renderer change.
# JDK: $JAVA_HOME, else Android Studio's bundled one.
set -euo pipefail
cd "$(dirname "$0")"
"$(git rev-parse --show-toplevel)/scripts/check-no-history.sh" "$(git rev-parse --show-prefix)"
if [ -z "${JAVA_HOME:-}" ] && [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi
if [ ! -f local.properties ] && [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Android/sdk"
fi
tasks=(
  spotlessCheck detekt
  :sanad:jvmTest
  :sanad:assembleAndroidMain :sanad:jvmJar
  :example:assembleRelease :example:lintRelease
)
if [ "$(uname)" = "Darwin" ]; then
  # Each iOS target builds on its own; the shared iosMain metadata step is left out, as the org app
  # leaves it out (Compose Multiplatform and AndroidX ship the same libraries under two names there).
  tasks+=(:sanad:iosSimulatorArm64Test :sanad:compileKotlinIosArm64 :sanad:linkDebugFrameworkIosSimulatorArm64)
fi
./gradlew --quiet "${tasks[@]}"
echo "[sdk/sanad/kmp] ok"
