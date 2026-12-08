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
#include <GC_MakeArcOfCircle.hxx>
#include <gp_Ax1.hxx>
#include <map>
#include <BRepBndLib.hxx>
#include <BRepTools.hxx>
#include <Bnd_Box.hxx>
#include <TopLoc_Location.hxx>
#include <cmath>
#include <TopExp_Explorer.hxx>
#include <TopoDS_Iterator.hxx>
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

std::mutex gMutex;
State gState = [] {
    State s;
    s.components.push_back(Component{1, "Component 1"});
    s.activeId = 1;
    s.nextId = 2;
    return s;
}();
std::vector<State> gUndo;
Model gCutTool;  // last cut preview's tool body

constexpr std::size_t kMaxUndo = 30;

int gBatch = 0;  // > 0: inside a timeline rebuild, which is one undo step
std::map<int, State> gCheckpoints;
int gNextCheckpoint = 1;

void pushUndo() {
    if (gBatch > 0) return;
    gUndo.push_back(gState);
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

Model combined(const State& s) {
    if (s.meshOnly) return s.meshShown;
    Model out;
    for (const auto& c : s.components) if (c.visible) append(out, c.shown);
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
                // Path: start point, then segments (0 = line to, 1 = arc through mid to).
                const int segments = int(next());
                double pu = next(), pv = next();
                BRepBuilderAPI_MakeWire wire;
                for (int k = 0; k < segments; ++k) {
                    const int kind = int(next());
                    if (kind == 1) {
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
        if (c.visible && !c.shape.IsNull()) { builder.Add(all, placed(c)); any = true; }
    }
    return any ? TopoDS_Shape(all) : TopoDS_Shape();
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
        if (c.visible && !c.shape.IsNull()) out.push_back({c.id, c.name, placed(c), c.placement, c.shape});
    }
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
        if (!fuse.IsDone()) return "Join failed for these shapes.";
        result = fuse.Shape();
    } else {
        BRepAlgoAPI_Cut cut(existing, tool);
        if (!cut.IsDone()) return "Cut failed for these shapes.";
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
        return std::string("Open CASCADE error: ") + e.GetMessageString();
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
        return std::string("Open CASCADE error: ") + e.GetMessageString();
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
        return std::string("Open CASCADE error: ") + e.GetMessageString();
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
        return std::string("Open CASCADE error: ") + e.GetMessageString();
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
        return std::string("Open CASCADE error: ") + e.GetMessageString();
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
    out = combined(gState);
    return true;
}

}  // namespace scad
