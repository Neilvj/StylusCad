// Internal to core/: lets file loading replace the current design.
#pragma once

#include <TopoDS_Shape.hxx>

#include "scad/core.h"

namespace scad::detail {

// A solid design (STEP, test part): can be extruded onto and cut.
void designSetShape(const TopoDS_Shape& shape, const Model& shown);

// A mesh only (STL): shown, but solid operations aren't possible on it.
void designSetMesh(const Model& shown);

// The committed solid (null when empty or mesh-only).
TopoDS_Shape designShape();

}  // namespace scad::detail
