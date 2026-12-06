#!/usr/bin/env bash
# The local gate of the Compose view renderer: warnings are errors everywhere. Formatting (ktlint
# through Spotless) and static analysis (detekt); every test on the JVM (the rules, the tokens,
# each golden fixture drawn light and dark against its golden image, and presses and forms); the
# common tests on the iOS simulator; the Android library and, on macOS, the iOS targets.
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
tasks=(spotlessCheck detekt :view:jvmTest :view:assembleAndroidMain :view:jvmJar :material:jvmTest :material:assembleAndroidMain)
if [ "$(uname)" = "Darwin" ]; then
  tasks+=(:view:iosSimulatorArm64Test :view:compileKotlinIosArm64 :material:compileKotlinIosArm64)
fi
./gradlew --quiet "${tasks[@]}"
echo "[sdk/ui/kmp] ok"
