# Shared settings for the build scripts. Sourced, not run.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TP="$ROOT/third_party"

# Pinned versions - change here only.
OCCT_TAG="V7_9_3"
FREECAD_TAG="1.0.2"
EIGEN_TAG="3.4.0"
BOOST_VER="1.86.0"
LIB3MF_TAG="v2.3.2"
NDK_VERSION="28.2.13676358"
ANDROID_PLATFORM="android-28"

die() { echo "ERROR: $*" >&2; exit 1; }

find_sdk() {
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [ -n "$SDK" ] || die "Set ANDROID_HOME to your Android SDK folder (Android Studio > Settings > Android SDK shows it)."
  [ -d "$SDK" ] || die "ANDROID_HOME points to '$SDK', which does not exist."
}

find_ndk() {
  find_sdk
  NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"
  [ -f "$NDK/build/cmake/android.toolchain.cmake" ] ||
    die "NDK $NDK_VERSION not found at '$NDK'. Install it in Android Studio: SDK Manager > SDK Tools > NDK (Side by side) > Show Package Details."
}

# Prefer cmake/ninja on PATH, else the copies Android Studio installs.
find_cmake() {
  if command -v cmake >/dev/null && command -v ninja >/dev/null; then
    CMAKE=cmake; NINJA=ninja; return
  fi
  find_sdk
  local dir
  dir="$(ls -d "$SDK"/cmake/*/bin 2>/dev/null | sort -V | tail -n 1 || true)"
  [ -n "$dir" ] || die "CMake not found. Install it: SDK Manager > SDK Tools > CMake."
  CMAKE="$dir/cmake"; NINJA="$dir/ninja"
}
