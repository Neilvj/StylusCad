#include <mutex>
#include <vector>

#include <BRepAlgoAPI_Cut.hxx>
#include <BRepAlgoAPI_Fuse.hxx>
#include <BRepBuilderAPI_MakeEdge.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeWire.hxx>
#include <BRepBuilderAPI_Transform.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <BRepPrimAPI_MakePrism.hxx>
#include <BRepTools.hxx>
#include <BRep_Builder.hxx>
#include <ShapeFix_Face.hxx>
#include <Standard_Failure.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Wire.hxx>
#include <gp_Ax2.hxx>
#include <gp_Circ.hxx>
#include <gp_Pln.hxx>
#include <gp_Trsf.hxx>
#include <gp_Vec.hxx>

#include "design_state.h"
#include "tessellate.h"
#include "test_part.h"

namespace scad {
namespace {

struct State {
    TopoDS_Shape shape;  // null = empty design
    bool meshOnly = false;
    Model shown;
};

std::mutex gMutex;
State gState;
std::vector<State> gUndo;
Model gCutTool;  // last cut preview's tool body

constexpr std::size_t kMaxUndo = 30;

void pushUndo() {
    gUndo.push_back(gState);
    if (gUndo.size() > kMaxUndo) gUndo.erase(gUndo.begin());
}

// The sketch plane: u, v axes in world space and the extrude direction
// (u x v, which points at a viewer facing the plane).
struct PlaneFrame {
    gp_Dir u, v, n;
    gp_Pnt point(double a, double b) const {
        return gp_Pnt(a * u.X() + b * v.X(), a * u.Y() + b * v.Y(), a * u.Z() + b * v.Z());
    }
};

PlaneFrame frameFor(int plane) {
    switch (plane) {
        case 1: return {gp_Dir(1, 0, 0), gp_Dir(0, 0, 1), gp_Dir(0, -1, 0)};  // XZ, front
        case 2: return {gp_Dir(0, 1, 0), gp_Dir(0, 0, 1), gp_Dir(1, 0, 0)};   // YZ, right
        default: return {gp_Dir(1, 0, 0), gp_Dir(0, 1, 0), gp_Dir(0, 0, 1)};  // XY, ground
    }
}

// Reads the profile layout described in core.h into faces on the plane.
std::vector<TopoDS_Face> buildFaces(const PlaneFrame& f, const std::vector<double>& data, std::string& error) {
    std::vector<TopoDS_Face> faces;
    std::size_t i = 0;
    auto next = [&]() -> double {
        if (i >= data.size()) throw Standard_Failure("profile data ended early");
        return data[i++];
    };
    const gp_Pln pln(gp_Ax3(gp_Pnt(0, 0, 0), f.n, f.u));

    const int regions = int(next());
    for (int r = 0; r < regions; ++r) {
        const int loops = int(next());
        std::vector<TopoDS_Wire> wires;
        for (int l = 0; l < loops; ++l) {
            const int type = int(next());
            if (type == 0) {
                const int n = int(next());
                BRepBuilderAPI_MakePolygon poly;
                for (int k = 0; k < n; ++k) {
                    const double a = next();
                    const double b = next();
                    poly.Add(f.point(a, b));
                }
                poly.Close();
                if (!poly.IsDone()) { error = "A sketch outline couldn't be closed."; return {}; }
                wires.push_back(poly.Wire());
            } else {
                const double cu = next(), cv = next(), radius = next();
                const gp_Circ circle(gp_Ax2(f.point(cu, cv), f.n, f.u), radius);
                wires.push_back(BRepBuilderAPI_MakeWire(BRepBuilderAPI_MakeEdge(circle).Edge()).Wire());
            }
        }
        if (wires.empty()) continue;

        BRepBuilderAPI_MakeFace maker(pln, wires[0], Standard_True);
        for (std::size_t w = 1; w < wires.size(); ++w) maker.Add(wires[w]);
        if (!maker.IsDone()) { error = "A sketch profile couldn't be turned into a face."; return {}; }
        // Holes need the opposite winding to the outline; let OCCT sort it out.
        ShapeFix_Face fix(maker.Face());
        fix.FixOrientation();
        fix.Perform();
        faces.push_back(TopoDS::Face(fix.Face()));
    }
    return faces;
}

}  // namespace

namespace detail {

void designSetShape(const TopoDS_Shape& shape, const Model& shown) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = State{shape, false, shown};
}

void designSetMesh(const Model& shown) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = State{TopoDS_Shape(), true, shown};
}

TopoDS_Shape designShape() {
    std::lock_guard lock(gMutex);
    return gState.shape;
}

}  // namespace detail

void designClear(Model& out) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = State{};
    out = gState.shown;
}

void designLoadTestPart(Model& out) {
    const TopoDS_Shape shape = detail::makeTestPart();
    Model shown;
    detail::tessellateShape(shape, 0.05, shown);
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = State{shape, false, shown};
    out = shown;
}

void designCurrent(Model& out) {
    std::lock_guard lock(gMutex);
    out = gState.shown;
}

std::string designExtrude(int plane, const std::vector<double>& profile, double distanceMm, double startOffsetMm,
                          bool symmetric, bool flip, ExtrudeOperation operation, bool commit, Model& out) {
    try {
        State current;
        {
            std::lock_guard lock(gMutex);
            current = gState;
        }
        if (current.meshOnly) {
            return "Extrude can't be combined with an STL mesh. Start a new design, or open a STEP file.";
        }
        if (distanceMm <= 0) return "Use a distance above zero.";
        if (operation != ExtrudeOperation::NewBody && current.shape.IsNull()) {
            return operation == ExtrudeOperation::Cut ? "There's no body to cut into yet. Use New body first."
                                                      : "There's no body to join to yet. Use New body first.";
        }

        const PlaneFrame f = frameFor(plane);
        std::string error;
        const std::vector<TopoDS_Face> faces = buildFaces(f, profile, error);
        if (!error.empty()) return error;
        if (faces.empty()) return "The sketch has no closed shapes to extrude.";

        gp_Vec dir(f.n);
        if (flip) dir.Reverse();
        // Where the extrusion starts: the start offset (along the plane's own
        // normal, whatever the direction), minus half the distance if symmetric.
        gp_Vec startShift = gp_Vec(f.n) * startOffsetMm;
        if (symmetric) startShift += dir * (-distanceMm / 2);
        gp_Trsf shift;
        shift.SetTranslation(startShift);
        const bool moved = startShift.Magnitude() > 1e-9;

        BRep_Builder builder;
        TopoDS_Compound tool;
        builder.MakeCompound(tool);
        for (const TopoDS_Face& face : faces) {
            const TopoDS_Shape base = moved ? BRepBuilderAPI_Transform(face, shift, Standard_True).Shape()
                                            : TopoDS_Shape(face);
            BRepPrimAPI_MakePrism prism(base, dir * distanceMm);
            if (!prism.IsDone()) return "The extrusion couldn't be built.";
            builder.Add(tool, prism.Shape());
        }

        TopoDS_Shape result;
        if (current.shape.IsNull()) {
            result = tool;
        } else if (operation == ExtrudeOperation::NewBody) {
            TopoDS_Compound both;
            builder.MakeCompound(both);
            builder.Add(both, current.shape);
            builder.Add(both, tool);
            result = both;
        } else if (operation == ExtrudeOperation::Join) {
            BRepAlgoAPI_Fuse fuse(current.shape, tool);
            if (!fuse.IsDone()) return "Join failed for these shapes.";
            result = fuse.Shape();
        } else {
            BRepAlgoAPI_Cut cut(current.shape, tool);
            if (!cut.IsDone()) return "Cut failed for these shapes.";
            result = cut.Shape();
        }
        if (result.IsNull()) return "The result is empty.";

        Model shown;
        detail::tessellateShape(result, detail::defaultChordTolerance(result), shown);
        out = shown;
        {
            Model toolShown;
            if (!commit && operation == ExtrudeOperation::Cut) {
                detail::tessellateShape(tool, detail::defaultChordTolerance(tool), toolShown);
            }
            std::lock_guard lock(gMutex);
            gCutTool = std::move(toolShown);
        }
        if (commit) {
            std::lock_guard lock(gMutex);
            pushUndo();
            gState = State{result, false, shown};
        }
        return {};
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

bool designHasShape() {
    std::lock_guard lock(gMutex);
    return !gState.shape.IsNull();
}

bool designIsMeshOnly() {
    std::lock_guard lock(gMutex);
    return gState.meshOnly;
}

std::string designSaveBrep(const std::string& path) {
    try {
        TopoDS_Shape shape;
        {
            std::lock_guard lock(gMutex);
            shape = gState.shape;
        }
        if (shape.IsNull()) return "There's no solid to save.";
        if (!BRepTools::Write(shape, path.c_str())) return "The design's geometry couldn't be written.";
        return {};
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    }
}

std::string designLoadBrep(const std::string& path, Model& out) {
    try {
        TopoDS_Shape shape;
        BRep_Builder builder;
        if (!BRepTools::Read(shape, path.c_str(), builder) || shape.IsNull()) {
            return "The project's geometry couldn't be read.";
        }
        Model shown;
        detail::tessellateShape(shape, detail::defaultChordTolerance(shape), shown);
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = State{shape, false, shown};
        out = shown;
        return {};
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    }
}

void designLastCutTool(Model& out) {
    std::lock_guard lock(gMutex);
    out = gCutTool;
}

bool designUndo(Model& out) {
    std::lock_guard lock(gMutex);
    if (gUndo.empty()) return false;
    gState = gUndo.back();
    gUndo.pop_back();
    out = gState.shown;
    return true;
}

}  // namespace scad
