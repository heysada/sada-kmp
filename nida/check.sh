#!/usr/bin/env bash
# The local gate: warnings are errors everywhere. Formatting (ktlint through Spotless) and static
# analysis (detekt); every test on the JVM (the engine against a stand-in service, and the
# composables drawing the design's own fixture views) and the engine's on the iOS simulator;
# Android builds of the library; and on macOS the iOS framework.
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
  :nida:jvmTest
  :nida:assembleAndroidMain :nida:jvmJar
)
if [ "$(uname)" = "Darwin" ]; then
  # The tests that run on iOS are the engine's (commonTest). Each iOS target builds on its own.
  tasks+=(:nida:iosSimulatorArm64Test :nida:compileKotlinIosArm64 :nida:linkDebugFrameworkIosSimulatorArm64)
fi
./gradlew --quiet "${tasks[@]}"
echo "[sdk/nida/kmp] ok"
