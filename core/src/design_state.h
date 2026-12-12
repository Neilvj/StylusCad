// Internal to core/: lets file loading replace the current design.
#pragma once

#include <mutex>
#include <functional>
#include <string>

#include <vector>

#include <Standard_Failure.hxx>
#include <TopoDS_Shape.hxx>
#include <gp_Trsf.hxx>

#include "scad/core.h"

namespace scad::detail {

// A plain-words message for an Open CASCADE failure during [what] ("Sweep", "Fillet"…).
std::string engineError(const char* what, const Standard_Failure& e);

// The one lock around the design state (recursive).
std::recursive_mutex& designMutex();

// A solid design (STEP, test part): can be extruded onto and cut.
void designSetShape(const TopoDS_Shape& shape, const Model& shown);

// A mesh only (STL): shown, but solid operations aren't possible on it.
void designSetMesh(const Model& shown);

// The committed solid (null when empty or mesh-only).
TopoDS_Shape designShape();

// Adds a component holding `shape` (undoable). The active one stays active.
// Returns "" or an error.
std::string designAddShapeComponent(const std::string& name, const TopoDS_Shape& shape, Model& out);

// Visible components that have bodies, placed in the world.
struct PlacedComponent {
    int id;
    std::string name;
    TopoDS_Shape shape;  // already placed
    gp_Trsf placement;
    TopoDS_Shape local;  // in component coordinates
};
std::vector<PlacedComponent> designPlacedComponents();

bool designPlacementOf(int id, gp_Trsf& out);

// Sets a component's placement (preview or committed, undoable).
std::string designSetPlacement(int id, const gp_Trsf& placement, bool commit, Model& out);

// Changes one component's bodies (component coordinates) through `change`,
// which returns "" or an error. Preview or committed (undoable).
std::string designModifyComponent(int id, const std::function<std::string(TopoDS_Shape&)>& change, bool commit,
                                  Model& out);

// A component's bodies (component coordinates, may be null) and placement.
bool designComponentShape(int id, TopoDS_Shape& local, gp_Trsf& placement);

// Print view (see print.cpp).
void designSetPrint(bool on, const gp_Trsf& orient);
void designSetPrintSupports(const TopoDS_Shape& supports);
TopoDS_Shape designPrintSupports();
// Visible components' bodies in the design's own orientation.
std::vector<TopoDS_Shape> designUnturnedShapes();

}  // namespace scad::detail
