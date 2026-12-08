// Internal to core/: turning OCCT shapes into GPU-ready models.
#pragma once

#include <TopoDS_Shape.hxx>
#include <gp_Dir.hxx>

#include "scad/core.h"

namespace scad::detail {

// Unit quaternion taking +Z to n (Filament's tangent-frame format).
void normalToQuaternion(const gp_Dir& n, float out[4]);

// Chord tolerance suited to the shape's size, in mm.
double defaultChordTolerance(const TopoDS_Shape& shape);

// Meshes faces and samples edges into `model` (replacing its contents).
void tessellateShape(const TopoDS_Shape& shape, double chordToleranceMm, Model& model);

}  // namespace scad::detail
