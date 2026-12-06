#!/usr/bin/env bash
# The local gate: warnings are errors everywhere. Formatting (ktlint through Spotless) and static
# analysis (detekt); the tests on the JVM (the real Sentry Java SDK with a recording transport:
# the DSN's URL, the envelopes, consent holding sessions back); the Android library and the demo
# app's minified release build (R8 over the SDK and sentry-android); the public ABI against
# athar/api/ (`./gradlew updateKotlinAbi` accepts a change).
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
./gradlew --quiet spotlessCheck detekt :athar:jvmTest :athar:assembleAndroidMain :athar:jvmJar \
  :athar:checkKotlinAbi :demo:assembleRelease
echo "[sdk/athar/kmp] ok"
