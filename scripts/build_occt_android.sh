#!/usr/bin/env bash
# Cross-compiles Open CASCADE for arm64-v8a as shared libraries (LGPL),
# without the visualization, Draw and application-framework modules.
# Takes 20-60 minutes the first time. Output: third_party/install/occt-android
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
find_ndk
find_cmake

SRC="$TP/occt"
BUILD="$TP/build/occt-android"
PREFIX="$TP/install/occt-android"
[ -d "$SRC" ] || die "OCCT source missing. Run scripts/fetch_deps.sh first."

"$CMAKE" -S "$SRC" -B "$BUILD" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM="$ANDROID_PLATFORM" \
  -DANDROID_STL=c++_shared \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
  -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_LIBRARY_TYPE=Shared \
  -DINSTALL_DIR="$PREFIX" \
  -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DINSTALL_DIR_LAYOUT=Unix \
  -DBUILD_MODULE_FoundationClasses=ON \
  -DBUILD_MODULE_ModelingData=ON \
  -DBUILD_MODULE_ModelingAlgorithms=ON \
  -DBUILD_MODULE_DataExchange=ON \
  -DBUILD_MODULE_Visualization=OFF \
  -DBUILD_MODULE_ApplicationFramework=OFF \
  -DBUILD_MODULE_Draw=OFF \
  -DBUILD_MODULE_DETools=OFF \
  -DBUILD_DOC_Overview=OFF \
  -DUSE_FREETYPE=OFF -DUSE_FREEIMAGE=OFF -DUSE_TK=OFF \
  -DUSE_OPENGL=OFF -DUSE_GLES2=OFF -DUSE_XLIB=OFF \
  -DUSE_RAPIDJSON=OFF -DUSE_DRACO=OFF -DUSE_TBB=OFF \
  -DUSE_VTK=OFF -DUSE_OPENVR=OFF -DUSE_FFMPEG=OFF

"$CMAKE" --build "$BUILD" --parallel
"$CMAKE" --install "$BUILD"

echo
echo "Built toolkits:"
ls "$PREFIX/lib" | grep -E '^libTK.*\.so$' | sed 's/^/  /'
echo
echo "Done. Open the project in Android Studio and run the app."
