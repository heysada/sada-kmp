#!/usr/bin/env bash
# The local gate: warnings are errors everywhere. Formatting (ktlint through Spotless) and static
# analysis (detekt); the test fixtures against the contract's message schemas; every test on the
# JVM (the wire, the stream, the store, client calls, and the screens' UI tests) and on the iOS
# simulator; Android builds of the library; and on macOS the iOS framework.
# JDK: $JAVA_HOME, else Android Studio's bundled one.
set -euo pipefail
cd "$(dirname "$0")"
"$(git rev-parse --show-toplevel)/scripts/check-no-history.sh" "$(git rev-parse --show-prefix)"
uv run --quiet --no-project --python ">=3.12" --with jsonschema --with referencing python scripts/validate_fixtures.py
if [ -z "${JAVA_HOME:-}" ] && [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi
if [ ! -f local.properties ] && [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
  export ANDROID_HOME="$HOME/Library/Android/sdk"
fi
tasks=(
  spotlessCheck detekt
  :rafiq:jvmTest
  :rafiq:assembleAndroidMain :rafiq:jvmJar
)
if [ "$(uname)" = "Darwin" ]; then
  # The tests that run on iOS are the core's (commonTest): none of them reads a Compose resource.
  # Each iOS target builds on its own. The shared iosMain metadata step is left out, as the org app
  # leaves it out: Compose Multiplatform and AndroidX ship the same libraries under two names there.
  tasks+=(:rafiq:iosSimulatorArm64Test :rafiq:compileKotlinIosArm64 :rafiq:linkDebugFrameworkIosSimulatorArm64)
fi
./gradlew --quiet "${tasks[@]}"
echo "[sdk/rafiq/kmp] ok"
