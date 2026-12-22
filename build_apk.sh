#!/usr/bin/env bash
# Build the IIAB Field Android app (Kotlin + Jetpack Compose).
#
# Requirements on the build machine:
#   - JDK 17 (JAVA_HOME)
#   - Android SDK with platforms;android-34 and build-tools;34.0.0 (ANDROID_HOME)
#
# Signing: create android/keystore.properties (gitignored) next to the Gradle
# project, pointing at android/keystore.p12. Without it the build falls back to
# debug signing. Keep the same key to install updates over an existing app.
#
# Usage:
#   ./build_apk.sh              # build release APK
#   ./build_apk.sh --install    # build and adb install -r over USB
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT/android"

: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
: "${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK with platform 34}"
export PATH="$JAVA_HOME/bin:$PATH"

./gradlew :app:assembleRelease --no-daemon
APK="app/build/outputs/apk/release/app-release.apk"
ls -lh "$APK"

if [[ "${1:-}" == "--install" ]]; then
  adb install -r "$APK"
fi
