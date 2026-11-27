#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$PROJECT_DIR"

if ! command -v gradle >/dev/null 2>&1; then
    echo "Gradle is not installed. Install a Gradle 8.7+ package in Termux first." >&2
    exit 1
fi

if ! command -v java >/dev/null 2>&1; then
    echo "Java is not installed. JDK 17 or newer is required." >&2
    exit 1
fi

JAVA_VERSION="$(java -version 2>&1 | awk -F '"' '/version/ { print $2; exit }')"
JAVA_MAJOR="${JAVA_VERSION%%.*}"
if [[ "$JAVA_VERSION" == 1.* ]]; then
    JAVA_MAJOR="${JAVA_VERSION#1.}"
    JAVA_MAJOR="${JAVA_MAJOR%%.*}"
fi
if [[ ! "$JAVA_MAJOR" =~ ^[0-9]+$ ]] || (( JAVA_MAJOR < 17 )); then
    echo "JDK 17 or newer is required; found '${JAVA_VERSION:-unknown}'." >&2
    exit 1
fi

if [[ -z "${ANDROID_HOME:-}" ]]; then
    if [[ -d "$HOME/android-sdk" ]]; then
        export ANDROID_HOME="$HOME/android-sdk"
    elif [[ -d "$HOME/Android/Sdk" ]]; then
        export ANDROID_HOME="$HOME/Android/Sdk"
    else
        echo "Android SDK not found. Set ANDROID_HOME to your SDK directory." >&2
        exit 1
    fi
fi
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"

if [[ ! -f "$ANDROID_HOME/platforms/android-34/android.jar" ]]; then
    echo "Android SDK Platform 34 is missing under: $ANDROID_HOME" >&2
    echo "Install platform android-34 with your SDK manager, then retry." >&2
    exit 1
fi

GRADLE_VERSION="$(gradle --version | awk '/^Gradle / { print $2; exit }')"
if [[ -z "$GRADLE_VERSION" ]]; then
    echo "Unable to determine Gradle version." >&2
    exit 1
fi

GRADLE_MAJOR="${GRADLE_VERSION%%.*}"
GRADLE_REST="${GRADLE_VERSION#*.}"
GRADLE_MINOR="${GRADLE_REST%%.*}"
if (( GRADLE_MAJOR < 8 || (GRADLE_MAJOR == 8 && GRADLE_MINOR < 7) )); then
    echo "Gradle 8.7 or newer is required; found $GRADLE_VERSION." >&2
    exit 1
fi

printf 'Building Shik with Gradle %s\n' "$GRADLE_VERSION"
printf 'ANDROID_HOME=%s\n' "$ANDROID_HOME"

GRADLE_ARGS=(--no-daemon --stacktrace assembleDebug)
if [[ -n "${SHIK_AAPT2_OVERRIDE:-}" ]]; then
    GRADLE_ARGS=(--no-daemon --stacktrace "-Pandroid.aapt2FromMavenOverride=${SHIK_AAPT2_OVERRIDE}" assembleDebug)
fi

gradle "${GRADLE_ARGS[@]}"

APK_PATH="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
if [[ -f "$APK_PATH" ]]; then
    echo "Build completed: $APK_PATH"
else
    echo "Gradle finished, but the expected APK was not found at: $APK_PATH" >&2
    exit 2
fi
