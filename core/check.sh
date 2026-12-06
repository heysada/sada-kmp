#!/usr/bin/env bash
# The local gate: warnings are errors everywhere. Formatting (ktlint through Spotless) and static
# analysis (detekt); every test on the JVM (the transport, the queue, consent and identity, the
# profiles calls, and their wire against apps/sites/public-api/profiles.json) and on the iOS simulator;
# the Android build; the public ABI against core/api/ (KGP's abiValidation; `./gradlew updateKotlinAbi`
# accepts a change); on macOS the XCFramework (SKIE) that sdk/ios's Swift package wraps; then the
# made-up-names dist pass: dist.py stages the core under another package and coordinate, publishes
# every target into a local repository and fails on any source name left in what it wrote.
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
tasks=(spotlessCheck detekt :core:jvmTest :core:assembleAndroidMain :core:jvmJar :core:checkKotlinAbi)
if [ "$(uname)" = "Darwin" ]; then
  tasks+=(:core:iosSimulatorArm64Test :core:assembleSdkCoreKitReleaseXCFramework)
fi
./gradlew --quiet "${tasks[@]}"
uv run --quiet --no-project --python ">=3.12" python dist.py --rename core=zz:core --out build/dist-renamed >/dev/null
echo "[sdk/kmp/core] ok"
