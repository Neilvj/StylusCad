#!/usr/bin/env bash
# Compiles Filament materials (app/src/main/materials/*.mat) to .filamat.
# Needs matc from the Filament release matching app/build.gradle.kts:
#   https://github.com/google/filament/releases (filament-vX.Y.Z-<os>.tgz, bin/matc)
# Usage: MATC=/path/to/matc bash scripts/compile_materials.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
MATC="${MATC:-matc}"
command -v "$MATC" >/dev/null || die "matc not found. Set MATC to its path."

OUT="$ROOT/app/src/main/assets/materials"
mkdir -p "$OUT"
for mat in "$ROOT"/app/src/main/materials/*.mat; do
  name="$(basename "$mat" .mat)"
  "$MATC" -p mobile -a opengl -a vulkan -o "$OUT/$name.filamat" "$mat"
  echo "compiled $name.filamat"
done
