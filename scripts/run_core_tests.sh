#!/usr/bin/env bash
# Desktop (Linux/macOS/WSL) check of the C++ core, without Android.
# Builds OCCT for the host once, then builds and runs core_tests.
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
command -v cmake >/dev/null || die "Install cmake and ninja for your desktop first."

PREFIX="$TP/install/occt-host"
if [ ! -f "$PREFIX/include/opencascade/Standard_Version.hxx" ]; then
  echo "Building OCCT for this computer (one time)…"
  cmake -S "$TP/occt" -B "$TP/build/occt-host" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release -DBUILD_LIBRARY_TYPE=Shared \
    -DINSTALL_DIR="$PREFIX" -DCMAKE_INSTALL_PREFIX="$PREFIX" -DINSTALL_DIR_LAYOUT=Unix \
    -DBUILD_MODULE_Visualization=OFF -DBUILD_MODULE_ApplicationFramework=OFF \
    -DBUILD_MODULE_Draw=OFF -DBUILD_MODULE_DETools=OFF -DBUILD_DOC_Overview=OFF \
    -DUSE_FREETYPE=OFF -DUSE_FREEIMAGE=OFF -DUSE_TK=OFF -DUSE_OPENGL=OFF \
    -DUSE_XLIB=OFF -DUSE_RAPIDJSON=OFF -DUSE_DRACO=OFF -DUSE_TBB=OFF -DUSE_VTK=OFF
  cmake --build "$TP/build/occt-host" --parallel
  cmake --install "$TP/build/occt-host"
fi
[ "${1:-}" = "--occt-only" ] && exit 0

cmake -S "$ROOT/core" -B "$TP/build/core-host" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release -DSCAD_BUILD_TESTS=ON -DSCAD_OCCT_DIR="$PREFIX"
cmake --build "$TP/build/core-host" --parallel
LD_LIBRARY_PATH="$PREFIX/lib:${LD_LIBRARY_PATH:-}" "$TP/build/core-host/core_tests"
