// Stylus CAD - portable C++20 modelling core.
// Nothing in core/ may include Android or JNI headers: the same code
// builds for Android (via app/src/main/cpp) and for desktop tests.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace scad {

struct CheckResult {
    bool ok = false;
    std::string message;
};

// Version string of the linked Open CASCADE build, e.g. "7.9.3".
std::string occtVersion();

// Builds a 30 x 20 x 10 mm block, cuts a 10 mm hole through it and
// checks the volume (expected 6000 - 250*pi = 5214.60 mm^3).
CheckResult checkSolidModelling();

// Meshes the same part the way the viewport will (0.1 mm chord tolerance)
// and reports the triangle count.
CheckResult checkMeshing();

// Solves a tiny sketch with PlaneGCS: point A fixed at the origin,
// point B horizontal from A at 50 mm. Expects B = (50, 0).
CheckResult checkSketchSolver();

// Triangle mesh ready for the GPU. Each vertex is 7 floats:
// position x, y, z (mm) then the surface orientation as a unit
// quaternion qx, qy, qz, qw (the form Filament's lit materials need).
struct Mesh {
    static constexpr int kFloatsPerVertex = 7;
    std::vector<float> vertices;
    std::vector<std::uint32_t> indices;
    float min[3] = {0, 0, 0};  // bounding box, mm
    float max[3] = {0, 0, 0};
};

// A model ready to show: surfaces plus the B-Rep edges as line segments
// (x0, y0, z0, x1, y1, z1 per segment, mm). STL files have no edges.
struct Model {
    Mesh mesh;
    std::vector<float> edges;
};

// Meshes the test part (block with hole) for the viewport.
Mesh tessellateTestPart(double chordToleranceMm = 0.05);

// The test part as a full model, with edges.
Model testPartModel();

// Opens a .step/.stp or .stl file. Returns an empty string on success,
// otherwise a short error for the user. Units: STEP is converted to mm,
// STL is taken as mm.
std::string loadModelFile(const std::string& path, Model& out);

// ---- The design: the solid being built ----
//
// One design at a time. Each call fills `out` with what to show.

// Empty design.
void designClear(Model& out);

// The test bracket as the design (a real solid you can extrude onto).
void designLoadTestPart(Model& out);

// The committed design, as last shown.
void designCurrent(Model& out);

enum class ExtrudeOperation : int { NewBody = 0, Join = 1, Cut = 2 };

// Extrudes closed sketch profiles. `plane`: 0 = XY, 1 = XZ, 2 = YZ (the
// sketch's u, v axes as in Kotlin's SketchPlane; positive distance goes
// towards a viewer facing the plane). Profile layout, all doubles:
//   [regionCount, then per region: loopCount, then per loop:
//      0 = polygon: pointCount, u0, v0, u1, v1, ...
//      1 = circle:  cu, cv, radius ]
// The first loop of a region is its outline, the rest are holes.
// startOffsetMm moves the start away from the sketch plane along its normal
// (negative = behind it), before the distance is applied.
// With commit = false the design is unchanged (a preview).
// Returns "" on success, otherwise a message for the user.
std::string designExtrude(int plane, const std::vector<double>& profile, double distanceMm, double startOffsetMm,
                          bool symmetric, bool flip, ExtrudeOperation operation, bool commit, Model& out);

// The extruded tool body of the last Cut preview (empty otherwise), so it
// can be shown see-through over the result.
void designLastCutTool(Model& out);

// ---- Export ----
// Each returns "" on success, otherwise a message for the user.

// STEP AP214, millimetres.
std::string designExportStep(const std::string& path);

// Binary STL, finely meshed, millimetres.
std::string designExportStl(const std::string& path);

// The 3D/3dmodel.model part of a 3MF file (the app zips it up): one
// welded triangle mesh (object) per body, millimetres.
std::string designExport3mfModel(const std::string& path);

// Wavefront OBJ: one welded mesh ("o Body_N") per body, millimetres.
std::string designExportObj(const std::string& path);

// Number of separate solid bodies in the design.
int designBodyCount();

// ---- Project files ----

// True when the design holds a solid (something a project can save).
bool designHasShape();

// True when the design is an STL mesh, which projects can't store yet.
bool designIsMeshOnly();

// Writes one component's bodies as an OCCT .brep file (exact geometry).
// Returns "empty" when the component has no bodies (nothing written).
std::string designSaveComponentBrep(int id, const std::string& path);

struct ComponentFile {
    std::string name;
    std::string brepPath;  // empty = no bodies
    bool visible = true;
    // Placement, 3x4 row-major (rotation | translation in mm). Identity by default.
    double placement[12] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
};

// Replaces the design with these components (undoable).
std::string designLoadComponents(const std::vector<ComponentFile>& files, int activeIndex, Model& out);

// ---- Components ----
// A design is a list of components; one is active and receives new
// extrudes. Part designs use one component, assemblies several.

struct ComponentInfo {
    int id;
    std::string name;
    int bodies;
    bool visible;
    bool active;
    double placement[12];  // component -> world, 3x4 row-major
};

std::vector<ComponentInfo> designComponents();

// Adds an empty component and makes it active (undoable). Returns its id.
int designAddComponent(const std::string& name, Model& out);

// Removes a component (undoable); the last one can't be removed.
bool designDeleteComponent(int id, Model& out);

void designSetActiveComponent(int id);
void designSetComponentVisible(int id, bool visible, Model& out);
void designRenameComponent(int id, const std::string& name);

// Inserts another design as one new component at the origin: its
// components' .brep files with their placements (12 numbers each).
std::string designInsertBrepComponent(const std::string& name, const std::vector<std::string>& paths,
                                     const std::vector<double>& placements, Model& out);

// ---- Selection and joints ----

enum class PickKind : int { Face = 0, FaceCentre = 1, CylinderAxis = 2, EdgeMiddle = 3, CircleCentre = 4, Vertex = 5 };

// What a tap hit: a component and a joint frame there (origin + axis),
// in world and in that component's own coordinates.
struct PickResult {
    bool found = false;
    int componentId = 0;
    PickKind kind = PickKind::Face;
    double world[6] = {};  // origin x, y, z, axis x, y, z
    double local[6] = {};
};

// Casts a ray (world mm) at the visible components. Within toleranceMm of
// a corner or an edge of the hit face, that wins: a round edge gives its
// centre and axis, a straight edge its middle; a round face gives its axis,
// a flat face its centre.
PickResult designPick(const double origin[3], const double direction[3], double toleranceMm);

enum class JointType : int { Rigid = 0, Revolute = 1, Slider = 2 };

// Places the moving component so its frame (component coordinates) meets
// the fixed component's frame, facing it (or the same way when flipped).
// value: rigid = offset along the axis mm, revolute = angle degrees,
// slider = distance mm. commit = false previews. "" or an error.
std::string designJoint(int movingId, const double movingFrame[6], int fixedId, const double fixedFrame[6],
                        JointType type, bool flip, double value, bool commit, Model& out);

// Components whose bodies overlap: names and the shared volume (mm^3).
struct Overlap {
    std::string a, b;
    double volume;
};
std::vector<Overlap> designCheckFit();

// Inserts a STEP file as a new component at the origin.
std::string designInsertStepComponent(const std::string& path, const std::string& name, Model& out);

// Positions a component: rotates it by angleDeg about a world axis
// (0 = X, 1 = Y, 2 = Z) through its centre, then moves it by dx, dy, dz mm.
// Its sketches move with it. commit = false previews. "" or an error.
std::string designMoveComponent(int id, double dx, double dy, double dz, int axis, double angleDeg, bool commit,
                                Model& out);

// Steps back one committed change. False when there's nothing to undo.
bool designUndo(Model& out);

// ---- Sketch solving ----
//
// The sketch itself lives in Kotlin; this just solves it. Geometry is a flat
// list of numbers (params): a point is two entries (x then y), a circle
// radius is one. Each constraint is 5 ints: {type, a, b, 0, 0}, where a and b
// are param indices (of a point's x, or of a radius), plus one value.
enum class SketchConstraint : int {
    Coincident = 1,  // points a, b
    Horizontal = 2,  // points a, b
    Vertical = 3,    // points a, b
    Distance = 4,    // points a, b, value mm
    Angle = 5,       // line a->b against +X, value radians
    Radius = 6,      // centre point a, radius param b, value mm
    FixX = 7,        // point a, value mm
    FixY = 8,        // point a, value mm
};

struct SketchResult {
    int status = 0;                // 0 solved, 1 couldn't solve, 2 conflicting
    int degreesOfFreedom = -1;     // 0 = fully constrained
    std::vector<int> conflicting;  // constraint numbers (0-based) in conflict
};

// Solves in place: params are updated only when solving succeeds.
SketchResult solveSketch(std::vector<double>& params,
                         const std::vector<int>& constraints,
                         const std::vector<double>& values);

}  // namespace scad
