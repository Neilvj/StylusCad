#include <functional>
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
#include <BRepPrimAPI_MakeRevol.hxx>
#include <BRepPrimAPI_MakeBox.hxx>
#include <BRepAlgoAPI_Common.hxx>
#include <BRepExtrema_DistShapeShape.hxx>
#include <BRepBuilderAPI_MakeVertex.hxx>
#include <TopoDS_Solid.hxx>
#include <GC_MakeArcOfCircle.hxx>
#include <BRepOffsetAPI_MakePipe.hxx>
#include <BRepOffsetAPI_ThruSections.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepBuilderAPI_MakeSolid.hxx>
#include <BRepBuilderAPI_MakeWire.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <ShapeUpgrade_UnifySameDomain.hxx>
#include <ShapeFix_Solid.hxx>
#include <TopoDS_Shell.hxx>
#include <Geom_BezierCurve.hxx>
#include <TColgp_Array1OfPnt.hxx>
#include <gp_Ax1.hxx>
#include <map>
#include <BRepBndLib.hxx>
#include <BRepTools.hxx>
#include <Bnd_Box.hxx>
#include <TopLoc_Location.hxx>
#include <cmath>
#include <TopExp_Explorer.hxx>
#include <TopoDS_Iterator.hxx>
#include <BRepBuilderAPI_Copy.hxx>
#include <TopoDS_Vertex.hxx>
#include <algorithm>
#include <string>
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

// A component: its own bodies (one shape, a compound when several) and
// visibility. Positions come in the next step (all at the origin for now).
// Bodies and sketches live in the component's own coordinates; placement
// puts the component in the world (moving it moves both).
struct Component {
    int id = 0;
    std::string name;
    TopoDS_Shape shape;  // null = no bodies yet; component coordinates
    bool visible = true;
    gp_Trsf placement;   // component -> world
    Model shown;         // tessellation of the placed shape, cached
};

struct State {
    std::vector<Component> components;
    int activeId = 0;
    int nextId = 1;
    bool meshOnly = false;  // an STL was opened: shown, not editable
    Model meshShown;
};

std::recursive_mutex gMutex;
State gState = [] {
    State s;
    s.components.push_back(Component{1, "Component 1"});
    s.activeId = 1;
    s.nextId = 2;
    return s;
}();
// Each undo entry is numbered, so the app can undo back to a known point
// (its own history and this one then stay in step).
struct UndoEntry { long serial; State state; };
std::vector<UndoEntry> gUndo;
long gUndoSerial = 0;
Model gCutTool;  // last cut preview's tool body

constexpr std::size_t kMaxUndo = 30;

int gBatch = 0;  // > 0: inside a timeline rebuild, which is one undo step
std::map<int, State> gCheckpoints;
int gNextCheckpoint = 1;

void pushUndo() {
    if (gBatch > 0) return;
    gUndo.push_back(UndoEntry{++gUndoSerial, gState});
    if (gUndo.size() > kMaxUndo) gUndo.erase(gUndo.begin());
}

State freshState(const std::string& firstName = "Component 1") {
    State s;
    s.components.push_back(Component{1, firstName});
    s.activeId = 1;
    s.nextId = 2;
    return s;
}

Component* find(State& s, int id) {
    for (auto& c : s.components) if (c.id == id) return &c;
    return nullptr;
}

Component& active(State& s) {
    Component* c = find(s, s.activeId);
    return c ? *c : s.components.front();
}

// Everything visible, as one model for the viewer.
void append(Model& dst, const Model& src) {
    if (src.mesh.indices.empty()) return;
    const auto base = std::uint32_t(dst.mesh.vertices.size() / Mesh::kFloatsPerVertex);
    const bool first = dst.mesh.indices.empty();
    dst.mesh.vertices.insert(dst.mesh.vertices.end(), src.mesh.vertices.begin(), src.mesh.vertices.end());
    for (std::uint32_t i : src.mesh.indices) dst.mesh.indices.push_back(base + i);
    for (int k = 0; k < 3; ++k) {
        dst.mesh.min[k] = first ? src.mesh.min[k] : std::min(dst.mesh.min[k], src.mesh.min[k]);
        dst.mesh.max[k] = first ? src.mesh.max[k] : std::max(dst.mesh.max[k], src.mesh.max[k]);
    }
    dst.edges.insert(dst.edges.end(), src.edges.begin(), src.edges.end());
}

// Print view: the design turned to its print orientation, plus support fins.
// Display, picking and export use it; modelling never does.
struct PrintState {
    bool on = false;
    gp_Trsf orient;
    TopoDS_Shape supports;  // print coordinates
};
PrintState gPrint;

// Section view: display only; the design itself isn't changed.
struct Section {
    bool on = false;
    int axis = 0;        // 0 X, 1 Y, 2 Z
    double offset = 0;   // mm
    bool flip = false;   // keep the + side instead of the - side
};
Section gSection;

TopoDS_Shape placed(const Component& c);

// The part of a shape on the kept side of the section plane (null if none).
TopoDS_Shape sectioned(const TopoDS_Shape& shape) {
    Bnd_Box box;
    BRepBndLib::Add(shape, box);
    if (box.IsVoid()) return {};
    double lo[3], hi[3];
    box.Get(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    for (int k = 0; k < 3; ++k) { lo[k] -= 1; hi[k] += 1; }
    const int a = gSection.axis;
    if (gSection.flip) lo[a] = std::max(lo[a], gSection.offset);
    else hi[a] = std::min(hi[a], gSection.offset);
    if (hi[a] - lo[a] < 1e-6) return {};
    const TopoDS_Shape keep = BRepPrimAPI_MakeBox(gp_Pnt(lo[0], lo[1], lo[2]), gp_Pnt(hi[0], hi[1], hi[2])).Shape();
    BRepAlgoAPI_Common common(shape, keep);
    return common.IsDone() ? common.Shape() : TopoDS_Shape();
}

Model tessellatedSection(const TopoDS_Shape& shape) {
    Model m;
    try {
        const TopoDS_Shape cut = sectioned(shape);
        if (!cut.IsNull()) detail::tessellateShape(cut, detail::defaultChordTolerance(shape), m);
    } catch (const Standard_Failure&) {
    }
    return m;
}

// Where a component is shown: its placement, turned for printing in the print view.
gp_Trsf viewOf(const Component& c) { return gPrint.on ? gPrint.orient * c.placement : c.placement; }

TopoDS_Shape placedView(const Component& c) {
    return c.shape.IsNull() ? c.shape : c.shape.Moved(TopLoc_Location(viewOf(c)));
}

Model combined(const State& s) {
    if (s.meshOnly) return s.meshShown;
    Model out;
    for (const auto& c : s.components) {
        if (!c.visible) continue;
        if (gSection.on && !c.shape.IsNull()) append(out, tessellatedSection(placedView(c)));
        else if (gPrint.on && !c.shape.IsNull()) {
            Model m;
            detail::tessellateShape(placedView(c), detail::defaultChordTolerance(c.shape), m);
            append(out, m);
        } else append(out, c.shown);
    }
    return out;
}

Model tessellated(const TopoDS_Shape& shape) {
    Model m;
    if (!shape.IsNull()) detail::tessellateShape(shape, detail::defaultChordTolerance(shape), m);
    return m;
}

TopoDS_Shape placed(const Component& c) {
    return c.shape.IsNull() ? c.shape : c.shape.Moved(TopLoc_Location(c.placement));
}

void refreshShown(Component& c) { c.shown = tessellated(placed(c)); }

// 3x4 row-major matrix (rotation | translation) <-> gp_Trsf.
void toMatrix(const gp_Trsf& t, double m[12]) {
    for (int r = 1; r <= 3; ++r) {
        for (int k = 1; k <= 4; ++k) m[(r - 1) * 4 + (k - 1)] = t.Value(r, k);
    }
}

gp_Trsf fromMatrix(const double m[12]) {
    gp_Trsf t;
    t.SetValues(m[0], m[1], m[2], m[3], m[4], m[5], m[6], m[7], m[8], m[9], m[10], m[11]);
    return t;
}

// The sketch plane: u, v axes in world space and the extrude direction
// (u x v, which points at a viewer facing the plane).
struct PlaneFrame {
    gp_Pnt o;
    gp_Dir u, v, n;
    gp_Pnt point(double a, double b) const {
        return gp_Pnt(o.X() + a * u.X() + b * v.X(), o.Y() + a * u.Y() + b * v.Y(), o.Z() + a * u.Z() + b * v.Z());
    }
};

PlaneFrame frameFrom(const SketchFrame& f) {
    const gp_Vec u(f.u[0], f.u[1], f.u[2]);
    gp_Vec v(f.v[0], f.v[1], f.v[2]);
    if (u.Magnitude() < 1e-12 || v.Magnitude() < 1e-12 || u.Crossed(v).Magnitude() < 1e-12) {
        throw Standard_Failure("The sketch plane is not valid.");
    }
    const gp_Dir du(u);
    // Make v exactly perpendicular to u.
    v = v - gp_Vec(du) * v.Dot(gp_Vec(du));
    const gp_Dir dv(v);
    return {gp_Pnt(f.o[0], f.o[1], f.o[2]), du, dv, gp_Dir(gp_Vec(du).Crossed(gp_Vec(dv)))};
}

// Reads the profile layout described in core.h into faces on the plane.
std::vector<TopoDS_Face> buildFaces(const PlaneFrame& f, const std::vector<double>& data, std::string& error) {
    std::vector<TopoDS_Face> faces;
    std::size_t i = 0;
    auto next = [&]() -> double {
        if (i >= data.size()) throw Standard_Failure("profile data ended early");
        return data[i++];
    };
    const gp_Pln pln(gp_Ax3(f.o, f.n, f.u));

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
            } else if (type == 2) {
                // Path: start point, then segments (0 = line to, 1 = arc through mid to,
                // 2 = cubic curve with two control points to; splines come as these).
                const int segments = int(next());
                double pu = next(), pv = next();
                BRepBuilderAPI_MakeWire wire;
                for (int k = 0; k < segments; ++k) {
                    const int kind = int(next());
                    if (kind == 2) {
                        const double au = next(), av = next(), bu = next(), bv = next(), eu = next(), ev = next();
                        TColgp_Array1OfPnt poles(1, 4);
                        poles(1) = f.point(pu, pv); poles(2) = f.point(au, av); poles(3) = f.point(bu, bv); poles(4) = f.point(eu, ev);
                        if (std::hypot(eu - pu, ev - pv) < 1e-9) { pu = eu; pv = ev; continue; }
                        Handle(Geom_BezierCurve) curve = new Geom_BezierCurve(poles);
                        wire.Add(BRepBuilderAPI_MakeEdge(curve).Edge());
                        pu = eu; pv = ev;
                    } else if (kind == 1) {
                        const double mu = next(), mv = next(), eu = next(), ev = next();
                        GC_MakeArcOfCircle arc(f.point(pu, pv), f.point(mu, mv), f.point(eu, ev));
                        if (!arc.IsDone()) { error = "An arc in the sketch couldn't be built."; return {}; }
                        wire.Add(BRepBuilderAPI_MakeEdge(arc.Value()).Edge());
                        pu = eu; pv = ev;
                    } else {
                        const double eu = next(), ev = next();
                        if (std::hypot(eu - pu, ev - pv) < 1e-9) continue;
                        wire.Add(BRepBuilderAPI_MakeEdge(f.point(pu, pv), f.point(eu, ev)).Edge());
                        pu = eu; pv = ev;
                    }
                    if (!wire.IsDone()) { error = "A sketch outline couldn't be joined up."; return {}; }
                }
                if (!wire.IsDone() || !wire.Wire().Closed()) { error = "A sketch outline isn't closed."; return {}; }
                wires.push_back(wire.Wire());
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

std::string engineError(const char* what, const Standard_Failure& e) {
    const std::string kind = e.DynamicType()->Name();
    const std::string detail = e.GetMessageString() ? e.GetMessageString() : "";
    std::string why;
    if (kind.find("ConstructionError") != std::string::npos || kind.find("DomainError") != std::string::npos)
        why = "the shape it would make isn't possible (a piece may be too thin, have no length, or turn back on itself). Try a slightly different size or position.";
    else if (kind.find("NotDone") != std::string::npos)
        why = "the geometry engine couldn't finish it. Shapes that only touch along an edge or at a point, or faces lying exactly on top of each other, often cause this; make them overlap a little (e.g. 0.1 mm).";
    else if (kind.find("OutOfRange") != std::string::npos || kind.find("NoSuchObject") != std::string::npos)
        why = "something it refers to has changed (an edge or face picked earlier may be gone). Pick it again.";
    else if (kind.find("NumericError") != std::string::npos || kind.find("DivideByZero") != std::string::npos)
        why = "a size came out as zero or too small to work with. Check the values.";
    else
        why = "the geometry engine ran into a problem it couldn't solve. Try a slightly different size, or do it in two smaller steps.";
    std::string out = (std::string(what) == "This" ? std::string("That") : std::string(what)) + " didn't work: " + why;
    // The engine's own words, for the error log and for fixing faults.
    out += " (" + kind + (detail.empty() ? "" : ": " + detail) + ")";
    return out;
}

// One lock for the whole design, shared with features.cpp and print.cpp.
// Recursive, so a locked function may call another locked one.
std::recursive_mutex& designMutex() { return gMutex; }


void designSetShape(const TopoDS_Shape& shape, const Model& shown) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = freshState("Imported");
    gState.components.front().shape = shape;
    gState.components.front().shown = shown;
}

void designSetMesh(const Model& shown) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = freshState();
    gState.meshOnly = true;
    gState.meshShown = shown;
}

TopoDS_Shape designShape() {
    std::lock_guard lock(gMutex);
    BRep_Builder builder;
    TopoDS_Compound all;
    builder.MakeCompound(all);
    bool any = false;
    for (const auto& c : gState.components) {
        if (c.visible && !c.shape.IsNull()) { builder.Add(all, placedView(c)); any = true; }
    }
    if (gPrint.on && !gPrint.supports.IsNull()) { builder.Add(all, gPrint.supports); any = true; }
    return any ? TopoDS_Shape(all) : TopoDS_Shape();
}

void designSetPrint(bool on, const gp_Trsf& orient) {
    std::lock_guard lock(gMutex);
    gPrint.on = on;
    gPrint.orient = orient;
    if (!on) gPrint.supports.Nullify();
}

void designSetPrintSupports(const TopoDS_Shape& supports) {
    std::lock_guard lock(gMutex);
    gPrint.supports = supports;
}

TopoDS_Shape designPrintSupports() {
    std::lock_guard lock(gMutex);
    return gPrint.supports;
}

std::vector<TopoDS_Shape> designUnturnedShapes() {
    std::lock_guard lock(gMutex);
    std::vector<TopoDS_Shape> out;
    for (const auto& c : gState.components) if (c.visible && !c.shape.IsNull()) out.push_back(placed(c));
    return out;
}

std::string designAddShapeComponent(const std::string& name, const TopoDS_Shape& shape, Model& out) {
    if (shape.IsNull()) return "There's nothing to insert.";
    Component c;
    c.name = name;
    c.shape = shape;
    refreshShown(c);  // placement is identity: inserted at the origin
    std::lock_guard lock(gMutex);
    if (gState.meshOnly) return "Components can't be added to an STL mesh design.";
    pushUndo();
    c.id = gState.nextId++;
    gState.components.push_back(std::move(c));
    out = combined(gState);
    return {};
}

std::vector<PlacedComponent> designPlacedComponents() {
    std::lock_guard lock(gMutex);
    std::vector<PlacedComponent> out;
    for (const auto& c : gState.components) {
        if (c.visible && !c.shape.IsNull()) out.push_back({c.id, c.name, placedView(c), viewOf(c), c.shape});
    }
    // Support fins export as their own part; id -1 (not a component, can't be picked for editing).
    if (gPrint.on && !gPrint.supports.IsNull()) out.push_back({-1, "Supports", gPrint.supports, gp_Trsf(), gPrint.supports});
    return out;
}

bool designPlacementOf(int id, gp_Trsf& out) {
    std::lock_guard lock(gMutex);
    if (Component* c = find(gState, id)) { out = c->placement; return true; }
    return false;
}

std::string designSetPlacement(int id, const gp_Trsf& placement, bool commit, Model& out) {
    State current;
    {
        std::lock_guard lock(gMutex);
        current = gState;
    }
    Component* c = find(current, id);
    if (!c) return "That component doesn't exist.";
    c->placement = placement;
    refreshShown(*c);
    out = combined(current);
    if (commit) {
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = current;
    }
    return {};
}

std::string designModifyComponent(int id, const std::function<std::string(TopoDS_Shape&)>& change, bool commit,
                                  Model& out) {
    State current;
    {
        std::lock_guard lock(gMutex);
        current = gState;
        gCutTool = Model();
    }
    if (current.meshOnly) return "An STL mesh can't be changed. Start a new design, or open a STEP file.";
    Component* c = find(current, id);
    if (!c) return "That component doesn't exist.";
    if (c->shape.IsNull()) return "That component has no bodies yet.";
    TopoDS_Shape shape = c->shape;
    if (std::string e = change(shape); !e.empty()) return e;
    if (shape.IsNull()) return "The result is empty.";
    c->shape = shape;
    c->visible = true;
    refreshShown(*c);
    out = combined(current);
    if (commit) {
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = current;
    }
    return {};
}

bool designComponentShape(int id, TopoDS_Shape& local, gp_Trsf& placement) {
    std::lock_guard lock(gMutex);
    Component* c = find(gState, id);
    if (!c) return false;
    local = c->shape;
    placement = c->placement;
    return true;
}

}  // namespace detail

int designCheckpoint() {
    std::lock_guard lock(gMutex);
    const int id = gNextCheckpoint++;
    gCheckpoints[id] = gState;
    return id;
}

bool designRestoreCheckpoint(int id, Model& out) {
    std::lock_guard lock(gMutex);
    auto it = gCheckpoints.find(id);
    if (it == gCheckpoints.end()) return false;
    gState = it->second;
    gCutTool = Model();
    out = combined(gState);
    return true;
}

void designForgetCheckpoints() {
    std::lock_guard lock(gMutex);
    gCheckpoints.clear();
}

void designBeginBatch() {
    std::lock_guard lock(gMutex);
    if (gBatch == 0) pushUndo();
    ++gBatch;
}

void designEndBatch() {
    std::lock_guard lock(gMutex);
    if (gBatch > 0) --gBatch;
}

void designClear(Model& out) {
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = freshState();
    out = combined(gState);
}

void designLoadTestPart(Model& out) {
    const TopoDS_Shape shape = detail::makeTestPart();
    Model shown;
    detail::tessellateShape(shape, 0.05, shown);
    std::lock_guard lock(gMutex);
    pushUndo();
    gState = freshState("Test bracket");
    gState.components.front().shape = shape;
    gState.components.front().shown = shown;
    out = combined(gState);
}

void designCurrent(Model& out) {
    std::lock_guard lock(gMutex);
    out = combined(gState);
}

namespace {

// Combines a new tool body with the target component per the operation.
// Returns "" and sets result, or an error.
std::string combineTool(const TopoDS_Shape& existing, const TopoDS_Shape& tool, ExtrudeOperation operation,
                        TopoDS_Shape& result) {
    BRep_Builder builder;
    if (existing.IsNull()) {
        result = tool;
    } else if (operation == ExtrudeOperation::NewBody) {
        TopoDS_Compound both;
        builder.MakeCompound(both);
        if (existing.ShapeType() == TopAbs_COMPOUND) {
            for (TopoDS_Iterator it(existing); it.More(); it.Next()) builder.Add(both, it.Value());
        } else {
            builder.Add(both, existing);
        }
        for (TopExp_Explorer it(tool, TopAbs_SOLID); it.More(); it.Next()) builder.Add(both, it.Current());
        result = both;
    } else if (operation == ExtrudeOperation::Join) {
        BRepAlgoAPI_Fuse fuse(existing, tool);
        if (!fuse.IsDone()) return "The new shape couldn't be joined to the body. This usually happens when they only touch along an edge or at a point, or have faces lying exactly on each other. Make them overlap a little (e.g. 0.1 mm), or choose New body.";
        result = fuse.Shape();
    } else {
        BRepAlgoAPI_Cut cut(existing, tool);
        if (!cut.IsDone()) return "The cut couldn't be made. This usually happens when the cutting shape only touches the body along an edge or at a point, or its faces lie exactly on the body's faces. Make it go a little past the surface (e.g. 0.1 mm).";
        result = cut.Shape();
    }
    if (result.IsNull()) return "The result is empty.";
    return {};
}

// Shared by extrude and revolve: applies `tool` to the active component.
std::string applyTool(State& current, const TopoDS_Shape& tool, ExtrudeOperation operation, bool commit, Model& out) {
    Component& target = active(current);
    TopoDS_Shape result;
    if (std::string e = combineTool(target.shape, tool, operation, result); !e.empty()) return e;
    target.shape = result;
    refreshShown(target);
    target.visible = true;
    out = combined(current);
    {
        Model toolShown;
        if (!commit && operation == ExtrudeOperation::Cut) toolShown = tessellated(tool.Moved(TopLoc_Location(target.placement)));
        std::lock_guard lock(gMutex);
        gCutTool = std::move(toolShown);
    }
    if (commit) {
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = current;
    }
    return {};
}

std::string checkTarget(const State& current, ExtrudeOperation operation, const char* what) {
    if (current.meshOnly) {
        return std::string(what) + " can't be combined with an STL mesh. Start a new design, or open a STEP file.";
    }
    const Component* target = nullptr;
    for (const auto& c : current.components) if (c.id == current.activeId) target = &c;
    if (!target) target = &current.components.front();
    if (operation != ExtrudeOperation::NewBody && target->shape.IsNull()) {
        return operation == ExtrudeOperation::Cut ? "The active component has no body to cut into yet. Use New body first."
                                                  : "The active component has no body to join to yet. Use New body first.";
    }
    return {};
}

}  // namespace

SketchFrame standardSketchFrame(int plane) {
    switch (plane) {
        case 1: return {{0, 0, 0}, {1, 0, 0}, {0, 0, 1}};  // XZ, front (normal -Y)
        case 2: return {{0, 0, 0}, {0, 1, 0}, {0, 0, 1}};  // YZ, right (normal +X)
        default: return {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}};  // XY, ground (normal +Z)
    }
}

std::string designExtrude(int plane, const std::vector<double>& profile, double distanceMm, double startOffsetMm,
                          bool symmetric, bool flip, ExtrudeOperation operation, bool commit, Model& out) {
    return designExtrudeOn(standardSketchFrame(plane), profile, distanceMm, startOffsetMm, symmetric, flip, operation,
                           commit, out);
}

std::string designExtrudeOn(const SketchFrame& frame, const std::vector<double>& profile, double distanceMm,
                            double startOffsetMm, bool symmetric, bool flip, ExtrudeOperation operation, bool commit,
                            Model& out) {
    try {
        State current;
        {
            std::lock_guard lock(gMutex);
            current = gState;
        }
        if (std::string e = checkTarget(current, operation, "Extrude"); !e.empty()) return e;
        if (distanceMm <= 0) return "Use a distance above zero.";

        const PlaneFrame f = frameFrom(frame);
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
        return applyTool(current, tool, operation, commit, out);
    } catch (const Standard_Failure& e) {
        return detail::engineError("Extrude", e);
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

std::string designRevolve(const SketchFrame& frame, const std::vector<double>& profile, const double axis[4],
                          double angleDeg, ExtrudeOperation operation, bool commit, Model& out) {
    try {
        State current;
        {
            std::lock_guard lock(gMutex);
            current = gState;
        }
        if (std::string e = checkTarget(current, operation, "Revolve"); !e.empty()) return e;
        if (std::abs(angleDeg) < 1e-6) return "Use an angle other than zero.";
        const PlaneFrame f = frameFrom(frame);
        const gp_Pnt a = f.point(axis[0], axis[1]);
        const gp_Pnt b = f.point(axis[2], axis[3]);
        if (a.Distance(b) < 1e-9) return "Pick a line for the axis.";
        const gp_Ax1 ax(a, gp_Dir(gp_Vec(a, b)));

        std::string error;
        const std::vector<TopoDS_Face> faces = buildFaces(f, profile, error);
        if (!error.empty()) return error;
        if (faces.empty()) return "The sketch has no closed shapes to revolve.";

        const double angle = std::clamp(angleDeg, -360.0, 360.0) * M_PI / 180.0;
        BRep_Builder builder;
        TopoDS_Compound tool;
        builder.MakeCompound(tool);
        for (const TopoDS_Face& face : faces) {
            BRepPrimAPI_MakeRevol revol(face, ax, angle, Standard_True);
            if (!revol.IsDone()) return "The revolve couldn't be built. The profile must not cross the axis.";
            builder.Add(tool, revol.Shape());
        }
        return applyTool(current, tool, operation, commit, out);
    } catch (const Standard_Failure& e) {
        return detail::engineError("Revolve", e);
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

namespace {

// An open path from [start u, start v, count, segments...] (see designSweep).
TopoDS_Wire pathWire(const PlaneFrame& f, const std::vector<double>& data, std::string& error) {
    if (data.size() < 3) { error = "The path is empty."; return {}; }
    std::size_t i = 0;
    auto next = [&]() { if (i >= data.size()) throw std::runtime_error("path data ended early"); return data[i++]; };
    double pu = next(), pv = next();
    const int count = int(next());
    BRepBuilderAPI_MakeWire wire;
    for (int k = 0; k < count; ++k) {
        const int kind = int(next());
        if (kind == 2) {
            const double au = next(), av = next(), bu = next(), bv = next(), eu = next(), ev = next();
            TColgp_Array1OfPnt poles(1, 4);
            poles(1) = f.point(pu, pv); poles(2) = f.point(au, av); poles(3) = f.point(bu, bv); poles(4) = f.point(eu, ev);
            if (std::hypot(eu - pu, ev - pv) > 1e-9) wire.Add(BRepBuilderAPI_MakeEdge(Handle(Geom_BezierCurve)(new Geom_BezierCurve(poles))).Edge());
            pu = eu; pv = ev;
        } else if (kind == 1) {
            const double mu = next(), mv = next(), eu = next(), ev = next();
            Handle(Geom_TrimmedCurve) arc = GC_MakeArcOfCircle(f.point(pu, pv), f.point(mu, mv), f.point(eu, ev)).Value();
            wire.Add(BRepBuilderAPI_MakeEdge(arc).Edge());
            pu = eu; pv = ev;
        } else {
            const double eu = next(), ev = next();
            if (std::hypot(eu - pu, ev - pv) > 1e-9) wire.Add(BRepBuilderAPI_MakeEdge(f.point(pu, pv), f.point(eu, ev)).Edge());
            pu = eu; pv = ev;
        }
    }
    if (!wire.IsDone()) { error = "The path's pieces don't join up."; return {}; }
    return wire.Wire();
}

}  // namespace

std::string designSweep(const SketchFrame& frame, const std::vector<double>& profile, const SketchFrame& pathFrame,
                        const std::vector<double>& path, ExtrudeOperation operation, bool commit, Model& out) {
    try {
        State current;
        { std::lock_guard lock(gMutex); current = gState; }
        if (std::string e = checkTarget(current, operation, "Sweep"); !e.empty()) return e;
        std::string error;
        const std::vector<TopoDS_Face> faces = buildFaces(frameFrom(frame), profile, error);
        if (!error.empty()) return error;
        if (faces.empty()) return "The profile sketch has no closed shapes to sweep.";
        const TopoDS_Wire wire = pathWire(frameFrom(pathFrame), path, error);
        if (!error.empty()) return error;
        BRep_Builder builder;
        TopoDS_Compound tool;
        builder.MakeCompound(tool);
        for (const TopoDS_Face& face : faces) {
            BRepOffsetAPI_MakePipe pipe(wire, face);
            pipe.Build();
            if (!pipe.IsDone() || pipe.Shape().IsNull())
                return "The sweep couldn't be built. Start the path on the profile, and keep its bends wider than the profile.";
            builder.Add(tool, pipe.Shape());
        }
        if (!BRepCheck_Analyzer(tool).IsValid())
            return "The sweep folds into itself. Use gentler bends in the path, or a smaller profile.";
        return applyTool(current, tool, operation, commit, out);
    } catch (const Standard_Failure& e) {
        return detail::engineError("Sweep", e);
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

std::string designLoft(const std::vector<SketchFrame>& frames, const std::vector<std::vector<double>>& profiles,
                       ExtrudeOperation operation, bool commit, Model& out) {
    try {
        State current;
        { std::lock_guard lock(gMutex); current = gState; }
        if (std::string e = checkTarget(current, operation, "Loft"); !e.empty()) return e;
        if (frames.size() < 2 || frames.size() != profiles.size()) return "Pick two or more sketches to loft between.";
        BRepOffsetAPI_ThruSections loft(Standard_True, Standard_False);
        for (std::size_t k = 0; k < frames.size(); ++k) {
            std::string error;
            const std::vector<TopoDS_Face> faces = buildFaces(frameFrom(frames[k]), profiles[k], error);
            if (!error.empty()) return error;
            if (faces.empty()) return "Sketch " + std::to_string(k + 1) + " has no closed shape.";
            loft.AddWire(BRepTools::OuterWire(faces.front()));
        }
        loft.CheckCompatibility(Standard_True);
        loft.Build();
        if (!loft.IsDone() || loft.Shape().IsNull())
            return "The loft couldn't be built. The sketches should sit on separate planes, one after another.";
        return applyTool(current, loft.Shape(), operation, commit, out);
    } catch (const Standard_Failure& e) {
        return detail::engineError("Loft", e);
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

std::string designMeshToSolid(Model& out) {
    try {
        Model mesh;
        {
            std::lock_guard lock(gMutex);
            if (!gState.meshOnly) return "This design is already solid.";
            mesh = gState.meshShown;
        }
        const auto& v = mesh.mesh.vertices; const auto& ix = mesh.mesh.indices;
        const std::size_t triangles = ix.size() / 3;
        if (triangles == 0) return "The mesh is empty.";
        if (triangles > 40000) return "The mesh has " + std::to_string(triangles) +
            " triangles; up to 40000 can be made solid on a phone. Reduce it first (e.g. Meshmixer's Reduce).";
        const int F = Mesh::kFloatsPerVertex;
        auto pt = [&](std::uint32_t i) { return gp_Pnt(v[i * F], v[i * F + 1], v[i * F + 2]); };
        BRepBuilderAPI_Sewing sewing(1e-3);
        for (std::size_t t = 0; t < triangles; ++t) {
            const gp_Pnt a = pt(ix[3 * t]), b = pt(ix[3 * t + 1]), c = pt(ix[3 * t + 2]);
            if (a.Distance(b) < 1e-7 || b.Distance(c) < 1e-7 || c.Distance(a) < 1e-7) continue;
            BRepBuilderAPI_MakePolygon poly(a, b, c, Standard_True);
            BRepBuilderAPI_MakeFace face(poly.Wire(), Standard_True);
            if (face.IsDone()) sewing.Add(face.Face());
        }
        sewing.Perform();
        TopoDS_Shape sewn = sewing.SewedShape();
        BRepBuilderAPI_MakeSolid solid;
        int shells = 0;
        for (TopExp_Explorer it(sewn, TopAbs_SHELL); it.More(); it.Next()) { solid.Add(TopoDS::Shell(it.Current())); ++shells; }
        if (shells == 0) return "The mesh couldn't be closed into a solid. It may have holes; repair it first.";
        ShapeFix_Solid fix(solid.Solid());
        fix.Perform();
        // Merge the many flat triangles into whole faces, so faces can be picked and edited.
        ShapeUpgrade_UnifySameDomain unify(fix.Solid(), Standard_True, Standard_True, Standard_False);
        unify.Build();
        const TopoDS_Shape result = unify.Shape();
        if (!BRepCheck_Analyzer(result).IsValid())
            return "The mesh couldn't be made into a clean solid. It may have holes or overlaps; repair it first.";
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = freshState("Imported");
        gState.components.front().shape = result;
        gState.components.front().shown = tessellated(result);
        out = combined(gState);
        return {};
    } catch (const Standard_Failure& e) {
        return detail::engineError("Making a solid", e);
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

bool designHasShape() {
    std::lock_guard lock(gMutex);
    for (const auto& c : gState.components) if (!c.shape.IsNull()) return true;
    return false;
}

bool designIsMeshOnly() {
    std::lock_guard lock(gMutex);
    return gState.meshOnly;
}

// ---- Components ----

std::vector<ComponentInfo> designComponents() {
    std::lock_guard lock(gMutex);
    std::vector<ComponentInfo> out;
    for (const auto& c : gState.components) {
        int bodies = 0;
        if (!c.shape.IsNull()) {
            for (TopExp_Explorer it(c.shape, TopAbs_SOLID); it.More(); it.Next()) ++bodies;
        }
        ComponentInfo info{c.id, c.name, bodies, c.visible, c.id == gState.activeId, {}};
        toMatrix(c.placement, info.placement);
        out.push_back(info);
    }
    return out;
}

int designAddComponent(const std::string& name, Model& out) {
    std::lock_guard lock(gMutex);
    pushUndo();
    const int id = gState.nextId++;
    gState.components.push_back(Component{id, name.empty() ? "Component " + std::to_string(id) : name});
    gState.activeId = id;
    out = combined(gState);
    return id;
}

bool designDeleteComponent(int id, Model& out) {
    std::lock_guard lock(gMutex);
    if (gState.components.size() <= 1 || !find(gState, id)) return false;
    pushUndo();
    std::erase_if(gState.components, [id](const Component& c) { return c.id == id; });
    if (!find(gState, gState.activeId)) gState.activeId = gState.components.front().id;
    out = combined(gState);
    return true;
}

void designSetActiveComponent(int id) {
    std::lock_guard lock(gMutex);
    if (find(gState, id)) gState.activeId = id;
}

void designSetComponentVisible(int id, bool visible, Model& out) {
    std::lock_guard lock(gMutex);
    if (Component* c = find(gState, id)) c->visible = visible;
    out = combined(gState);
}

void designRenameComponent(int id, const std::string& name) {
    std::lock_guard lock(gMutex);
    if (Component* c = find(gState, id); c && !name.empty()) c->name = name;
}

// ---- Project files ----

std::string designSaveComponentBrep(int id, const std::string& path) {
    try {
        TopoDS_Shape shape;
        {
            std::lock_guard lock(gMutex);
            if (Component* c = find(gState, id)) shape = c->shape;
        }
        if (shape.IsNull()) return "empty";
        if (!BRepTools::Write(shape, path.c_str())) return "The design's geometry couldn't be written.";
        return {};
    } catch (const Standard_Failure& e) {
        return detail::engineError("Saving", e);
    }
}

std::string designLoadComponents(const std::vector<ComponentFile>& files, int activeIndex, Model& out) {
    try {
        State loaded;
        for (const ComponentFile& f : files) {
            Component c;
            c.id = loaded.nextId++;
            c.name = f.name;
            c.visible = f.visible;
            c.placement = fromMatrix(f.placement);
            if (!f.brepPath.empty()) {
                BRep_Builder builder;
                if (!BRepTools::Read(c.shape, f.brepPath.c_str(), builder) || c.shape.IsNull()) {
                    return "The geometry of \"" + f.name + "\" couldn't be read.";
                }
                refreshShown(c);
            }
            loaded.components.push_back(std::move(c));
        }
        if (loaded.components.empty()) loaded = freshState();
        const int index = (activeIndex >= 0 && std::size_t(activeIndex) < loaded.components.size()) ? activeIndex : 0;
        loaded.activeId = loaded.components[std::size_t(index)].id;
        std::lock_guard lock(gMutex);
        pushUndo();
        gState = std::move(loaded);
        out = combined(gState);
        return {};
    } catch (const Standard_Failure& e) {
        return detail::engineError("Opening", e);
    }
}

std::string designMoveComponent(int id, double dx, double dy, double dz, int axis, double angleDeg, bool commit,
                                Model& out) {
    try {
        State current;
        {
            std::lock_guard lock(gMutex);
            current = gState;
        }
        Component* c = find(current, id);
        if (!c) return "That component doesn't exist.";

        // Rotate about an axis through the component's centre, then move.
        gp_Pnt pivot(0, 0, 0);
        if (!c->shape.IsNull()) {
            Bnd_Box box;
            BRepBndLib::Add(placed(*c), box);
            if (!box.IsVoid()) {
                double x0, y0, z0, x1, y1, z1;
                box.Get(x0, y0, z0, x1, y1, z1);
                pivot = gp_Pnt((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2);
            }
        }
        gp_Trsf rotation;
        if (std::abs(angleDeg) > 1e-12) {
            const gp_Dir dir = axis == 0 ? gp_Dir(1, 0, 0) : axis == 1 ? gp_Dir(0, 1, 0) : gp_Dir(0, 0, 1);
            rotation.SetRotation(gp_Ax1(pivot, dir), angleDeg * M_PI / 180.0);
        }
        gp_Trsf move;
        move.SetTranslation(gp_Vec(dx, dy, dz));
        c->placement = move * rotation * c->placement;
        refreshShown(*c);
        out = combined(current);
        if (commit) {
            std::lock_guard lock(gMutex);
            pushUndo();
            gState = current;
        }
        return {};
    } catch (const Standard_Failure& e) {
        return detail::engineError("Move", e);
    }
}

std::string designInsertBrepComponent(const std::string& name, const std::vector<std::string>& paths,
                                     const std::vector<double>& placements, Model& out) {
    try {
        BRep_Builder builder;
        TopoDS_Compound all;
        builder.MakeCompound(all);
        bool any = false;
        for (std::size_t i = 0; i < paths.size(); ++i) {
            TopoDS_Shape shape;
            if (!BRepTools::Read(shape, paths[i].c_str(), builder) || shape.IsNull()) {
                return "The geometry of \"" + name + "\" couldn't be read.";
            }
            gp_Trsf where;
            if (placements.size() >= (i + 1) * 12) where = fromMatrix(&placements[i * 12]);
            builder.Add(all, shape.Moved(TopLoc_Location(where)));
            any = true;
        }
        if (!any) return "That design has no bodies to insert.";
        return detail::designAddShapeComponent(name, all, out);
    } catch (const Standard_Failure& e) {
        return detail::engineError("Insert", e);
    }
}

void designLastCutTool(Model& out) {
    std::lock_guard lock(gMutex);
    out = gCutTool;
}

void designSetSection(bool on, int axis, double offset, bool flip, Model& out) {
    std::lock_guard lock(gMutex);
    gSection = Section{on, std::clamp(axis, 0, 2), offset, flip};
    out = combined(gState);
}

void designCurrentCoarse(Model& out) {
    std::lock_guard lock(gMutex);
    if (gState.meshOnly || gSection.on) { out = combined(gState); return; }
    for (const auto& c : gState.components) {
        if (!c.visible || c.shape.IsNull()) continue;
        const TopoDS_Shape shape = placedView(c);
        Model m;
        try {
            // A fresh, coarser mesh: copy so the fine triangulation on the shape stays.
            BRepBuilderAPI_Copy copy(shape, Standard_True, Standard_False);
            detail::tessellateShape(copy.Shape(), detail::defaultChordTolerance(shape) * 6, m);
        } catch (const Standard_Failure&) {
            m = c.shown;
        }
        append(out, m);
    }
}

namespace {
std::vector<TopoDS_Shape> solidList(const TopoDS_Shape& shape) {
    std::vector<TopoDS_Shape> out;
    if (shape.IsNull()) return out;
    for (TopExp_Explorer it(shape, TopAbs_SOLID); it.More(); it.Next()) out.push_back(it.Current());
    return out;
}

int nearestSolid(const std::vector<TopoDS_Shape>& solids, const double p[3]) {
    const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(gp_Pnt(p[0], p[1], p[2])).Vertex();
    int best = -1;
    double bestDist = 1e300;
    for (std::size_t i = 0; i < solids.size(); ++i) {
        BRepExtrema_DistShapeShape d(probe, solids[i]);
        if (d.IsDone() && d.Value() < bestDist) { bestDist = d.Value(); best = int(i); }
    }
    return best;
}

TopoDS_Shape compoundOf(const std::vector<TopoDS_Shape>& solids) {
    if (solids.empty()) return {};
    if (solids.size() == 1) return solids.front();
    BRep_Builder b;
    TopoDS_Compound c;
    b.MakeCompound(c);
    for (const auto& s : solids) b.Add(c, s);
    return c;
}
}  // namespace

std::string designCombine(int targetId, const double targetPoint[3], const std::vector<Ref>& tools, int operation,
                          bool keepTools, bool commit, Model& out) {
    try {
        State current;
        {
            std::lock_guard lock(gMutex);
            current = gState;
            gCutTool = Model();
        }
        Component* target = find(current, targetId);
        if (!target || target->shape.IsNull()) return "Tap the body to keep (the target).";
        std::vector<TopoDS_Shape> targetSolids = solidList(target->shape);
        const int ti = nearestSolid(targetSolids, targetPoint);
        if (ti < 0) return "Tap the body to keep (the target).";
        if (tools.empty()) return "Tap the bodies to combine with it.";
        TopoDS_Shape result = targetSolids[std::size_t(ti)];
        const gp_Trsf toTarget = target->placement.Inverted();

        // Which solids get used up, per component.
        std::map<int, std::vector<TopoDS_Shape>> used;
        for (const Ref& r : tools) {
            Component* c = find(current, r.componentId);
            if (!c || c->shape.IsNull()) continue;
            std::vector<TopoDS_Shape> solids = solidList(c->shape);
            const int i = nearestSolid(solids, r.point);
            if (i < 0) continue;
            const TopoDS_Shape& solid = solids[std::size_t(i)];
            if (c->id == targetId && solid.IsSame(targetSolids[std::size_t(ti)])) continue;
            bool dup = false;
            for (const auto& u : used[c->id]) if (u.IsSame(solid)) dup = true;
            if (dup) continue;
            used[c->id].push_back(solid);
            const TopoDS_Shape tool = solid.Moved(TopLoc_Location(toTarget * c->placement));
            if (operation == 0) {
                BRepAlgoAPI_Fuse op(result, tool);
                if (!op.IsDone()) return "These bodies couldn't be joined. They may only touch along an edge or at a point; move one so they overlap a little.";
                result = op.Shape();
            } else if (operation == 1) {
                BRepAlgoAPI_Cut op(result, tool);
                if (!op.IsDone()) return "One body couldn't be cut from the other. They may only touch along an edge or at a point; move one so they overlap a little.";
                result = op.Shape();
            } else {
                BRepAlgoAPI_Common op(result, tool);
                if (!op.IsDone()) return "Intersect failed for these bodies.";
                result = op.Shape();
            }
        }
        if (used.empty()) return "Tap the bodies to combine with it.";

        // Put the result in place of the target body; drop used tools unless kept.
        std::vector<TopoDS_Shape> keep;
        for (std::size_t i = 0; i < targetSolids.size(); ++i) {
            if (int(i) == ti) continue;
            bool gone = false;
            if (!keepTools) for (const auto& u : used[targetId]) if (u.IsSame(targetSolids[i])) gone = true;
            if (!gone) keep.push_back(targetSolids[i]);
        }
        const std::vector<TopoDS_Shape> made = solidList(result);
        keep.insert(keep.end(), made.begin(), made.end());
        target->shape = compoundOf(keep);
        refreshShown(*target);
        if (!keepTools) {
            for (auto& [id, list] : used) {
                if (id == targetId) continue;
                Component* c = find(current, id);
                std::vector<TopoDS_Shape> rest;
                for (const auto& s : solidList(c->shape)) {
                    bool gone = false;
                    for (const auto& u : list) if (u.IsSame(s)) gone = true;
                    if (!gone) rest.push_back(s);
                }
                c->shape = compoundOf(rest);
                refreshShown(*c);
            }
        }
        out = combined(current);
        if (commit) {
            std::lock_guard lock(gMutex);
            pushUndo();
            gState = current;
        }
        return {};
    } catch (const Standard_Failure& e) {
        return detail::engineError("Combine", e);
    }
}

bool designUndo(Model& out) {
    std::lock_guard lock(gMutex);
    if (gUndo.empty()) return false;
    gState = gUndo.back().state;
    gUndo.pop_back();
    out = combined(gState);
    return true;
}

long designUndoMark() {
    std::lock_guard lock(gMutex);
    return gUndoSerial;
}

int designUndoTo(long mark, Model& out) {
    std::lock_guard lock(gMutex);
    // Nothing changed in the engine since the mark (e.g. a rename): nothing to do.
    if (gUndo.empty() || gUndo.back().serial <= mark) return 0;
    // The state at the mark is in the entry pushed right after it; if that has
    // been dropped (history limit), going back that far isn't possible.
    auto first = std::find_if(gUndo.begin(), gUndo.end(), [&](const UndoEntry& e) { return e.serial > mark; });
    if (first == gUndo.end() || first->serial != mark + 1) return -1;
    gState = first->state;
    gUndo.erase(first, gUndo.end());
    out = combined(gState);
    return 1;
}

}  // namespace scad
