// Internal to core/: lets file loading replace the current design.
#pragma once

#include <string>

#include <TopoDS_Shape.hxx>

#include "scad/core.h"

namespace scad::detail {

// A solid design (STEP, test part): can be extruded onto and cut.
void designSetShape(const TopoDS_Shape& shape, const Model& shown);

// A mesh only (STL): shown, but solid operations aren't possible on it.
void designSetMesh(const Model& shown);

// The committed solid (null when empty or mesh-only).
TopoDS_Shape designShape();

// Adds a component holding `shape` (undoable). The active one stays active.
// Returns "" or an error.
std::string designAddShapeComponent(const std::string& name, const TopoDS_Shape& shape, Model& out);

}  // namespace scad::detail
