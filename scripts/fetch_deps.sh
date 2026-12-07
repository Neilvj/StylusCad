#!/usr/bin/env bash
# Downloads every third-party source into third_party/. Safe to re-run.
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
mkdir -p "$TP"
cd "$TP"

clone() {  # clone <dir> <tag> <url>
  if [ -d "$1" ]; then echo "= $1 already present"; return; fi
  echo "+ $1 ($2)"
  git clone --depth 1 --branch "$2" "$3" "$1"
}

# Open CASCADE (LGPL-2.1 + exception): solids, STEP/STL, meshing.
clone occt "$OCCT_TAG" https://github.com/Open-Cascade-SAS/OCCT.git

# PlaneGCS (LGPL-2.1): only the solver folder and one Boost wrapper header.
# FreeCAD's own config headers pull in Qt, so solver/shim stands in for them.
if [ ! -d freecad ]; then
  echo "+ freecad/planegcs ($FREECAD_TAG)"
  git clone --depth 1 --branch "$FREECAD_TAG" --filter=blob:none --sparse https://github.com/FreeCAD/FreeCAD.git freecad
  git -C freecad sparse-checkout set --no-cone \
    /src/Mod/Sketcher/App/planegcs/ \
    /src/boost_graph_adjacency_list.hpp
else
  echo "= freecad already present"
fi

# Eigen (MPL-2.0): header-only maths for PlaneGCS.
clone eigen "$EIGEN_TAG" https://gitlab.com/libeigen/eigen.git

# Boost (BSL-1.0): PlaneGCS uses a few header-only parts. Headers only, no build.
if [ ! -d boost/boost ]; then
  echo "+ boost headers ($BOOST_VER)"
  v="${BOOST_VER//./_}"
  mkdir -p boost
  curl -L --fail "https://archives.boost.io/release/$BOOST_VER/source/boost_$v.tar.gz" |
    tar -xz -C boost --strip-components=1 "boost_$v/boost"
else
  echo "= boost already present"
fi

# lib3mf (BSD): 3MF export. Fetched now, built in Phase 6.
clone lib3mf "$LIB3MF_TAG" https://github.com/3MFConsortium/lib3mf.git

echo
echo "Done. Next: scripts/build_occt_android.sh"
