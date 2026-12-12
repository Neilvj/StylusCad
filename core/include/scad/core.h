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

// A sketch plane in component coordinates: origin, u axis, v axis (mm and
// unit vectors). Extrudes go along u x v.
struct SketchFrame {
    double o[3];
    double u[3];
    double v[3];
};

// The frame of a standard plane (0 = XY, 1 = XZ, 2 = YZ).
SketchFrame standardSketchFrame(int plane);

// Extrude on any sketch plane (sketch on a face). Profile loops may also be
//   2 = path: segmentCount, u0, v0, then per segment:
//       0 (line): u, v   or   1 (arc through a middle point): um, vm, u, v
std::string designExtrudeOn(const SketchFrame& frame, const std::vector<double>& profile, double distanceMm,
                            double startOffsetMm, bool symmetric, bool flip, ExtrudeOperation operation, bool commit,
                            Model& out);

// Revolves profiles about the line axis[0..1] -> axis[2..3] (sketch u, v)
// by angleDeg (negative = the other way, 360 = all round).
std::string designRevolve(const SketchFrame& frame, const std::vector<double>& profile, const double axis[4],
                          double angleDeg, ExtrudeOperation operation, bool commit, Model& out);

// Sweep: the profile's closed shapes moved along a path. The path is
// [start u, start v, segment count, segments...] in its own frame, with the
// same segment kinds as a profile path (0 line, 1 arc through mid, 2 cubic).
std::string designSweep(const SketchFrame& frame, const std::vector<double>& profile,
                        const SketchFrame& pathFrame, const std::vector<double>& path,
                        ExtrudeOperation operation, bool commit, Model& out);

// Loft: a smooth solid through the outer outline of each section's first
// closed shape, in order (two or more sections).
std::string designLoft(const std::vector<SketchFrame>& frames, const std::vector<std::vector<double>>& profiles,
                       ExtrudeOperation operation, bool commit, Model& out);

// An opened STL mesh made into an editable solid (flat faces merged).
std::string designMeshToSolid(Model& out);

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

// ---- Timeline rebuilds ----
// The app keeps the feature list; to change an earlier feature it restores
// the design as it was before that feature and applies the rest again.

// Saves the committed design; returns an id for designRestoreCheckpoint.
int designCheckpoint();
// Makes a saved design the committed one (no undo step). False if unknown.
bool designRestoreCheckpoint(int id, Model& out);
void designForgetCheckpoints();
// Everything between begin and end is one undo step.
void designBeginBatch();
void designEndBatch();

// ---- Selecting faces, edges and corners ----

enum class RefKind : int { Face = 0, Edge = 1, Vertex = 2 };

// A face, edge or corner of a component, found again by the point (in
// component coordinates) that lies on it.
struct Ref {
    int componentId = 0;
    RefKind kind = RefKind::Face;
    double point[3] = {};
};

struct SelectResult {
    bool found = false;
    Ref ref;
    double world[3] = {};     // the point in the world
    bool planar = false;      // a flat face (can be sketched on)
    SketchFrame plane{};      // that face as a sketch plane, component coordinates
    double normal[3] = {};    // outward normal at the point, component coordinates
};

// Which kinds a tap may select: bit 0 face, bit 1 edge, bit 2 corner.
// With faces off, the nearest edge or corner of the tapped face is taken.
SelectResult designSelect(const double origin[3], const double direction[3], double toleranceMm, int kinds);

// Line segments (world mm, 6 floats each) outlining a selection.
std::vector<float> designRefOutline(const Ref& ref);

struct Measurement {
    std::string text;         // what to show, several lines
    double from[3] = {}, to[3] = {};  // closest points (world), when two are measured
    bool hasLine = false;
};

// One selection: its size (length, radius, area, position). Two: the
// shortest distance between them, plus the angle when both are flat or straight.
Measurement designMeasure(const std::vector<Ref>& refs);

// ---- Solid features (change one component; commit = false previews) ----

std::string designFillet(int componentId, const std::vector<Ref>& edges, double radiusMm, bool commit, Model& out);
std::string designChamfer(int componentId, const std::vector<Ref>& edges, double distanceMm, bool commit, Model& out);
// Hollows the body, removing the given faces; walls thicknessMm thick, inwards.
std::string designShell(int componentId, const std::vector<Ref>& faces, double thicknessMm, bool commit, Model& out);
// A round hole at a point of a face, going in against `normal` (component
// coordinates). depthMm <= 0 goes all the way through. A counterbore is
// added when its diameter is larger than the hole's.
std::string designHole(int componentId, const double point[3], const double normal[3], double diameterMm,
                       double depthMm, double counterboreDiameterMm, double counterboreDepthMm, bool commit,
                       Model& out);
// Copies the body that holds `body`: kind 0 in a row along axis (0 X, 1 Y,
// 2 Z of the component), `spacing` mm apart; kind 1 round that axis through
// the component origin, spread over `spacing` degrees (360 = all round).
// count includes the original. join = fuse copies into the body.
std::string designPattern(int componentId, const Ref& body, int kind, int axis, int count, double spacing,
                          bool join, bool commit, Model& out);

// ---- More features ----

// Lines/arcs/circles of an edge, a face's edges or a corner, flattened onto a
// sketch plane (frame in the sketch component's coordinates). Appends items:
//   0 line: u0, v0, u1, v1   1 circle: cu, cv, r   2 arc: u0, v0, um, vm, u1, v1
//   3 point: u, v
std::string designProject(int sketchComponentId, const SketchFrame& frame, const Ref& ref, std::vector<double>& out);

// Joins (0), cuts (1) or intersects (2) the body at targetPoint (target
// component coordinates) with the tapped tool bodies (any components).
// Tools are used up unless keepTools.
std::string designCombine(int targetId, const double targetPoint[3], const std::vector<Ref>& tools, int operation,
                          bool keepTools, bool commit, Model& out);

// Tilts faces by angleDeg for moulding/printing; pull direction = component axis (0 X, 1 Y, 2 Z),
// hinged at the body's lowest point along it.
std::string designDraft(int componentId, const std::vector<Ref>& faces, int axis, double angleDeg, bool commit, Model& out);

// Pushes (negative) or pulls (positive) a flat face along its normal.
std::string designPressPull(int componentId, const Ref& face, double distanceMm, bool commit, Model& out);

// Splits the body at `body` in two with a plane (component coordinates).
std::string designSplit(int componentId, const Ref& body, const SketchFrame& plane, bool commit, Model& out);

// Mirror a body through a plane: as a new body, or joined to the original.
std::string designMirror(int componentId, const Ref& body, const SketchFrame& plane, bool join, bool commit, Model& out);

// Section view (display only): keeps the side below `offset` along the
// world axis (above when flip). Off shows everything.
void designSetSection(bool on, int axis, double offset, bool flip, Model& out);

// The design meshed coarsely, for fast orbiting of big models.
void designCurrentCoarse(Model& out);

// ---- Print view ----

struct PrintInfo {
    double height = 0;         // mm, as printed
    double size[3] = {};       // x, y, z extent
    int overhangFaces = 0;     // faces that need support
    double overhangArea = 0;   // mm^2
};

// Turns the design for printing (rot: 3x3 row-major, world -> print), sits it
// on the bed centred on the origin, and finds overhangs steeper than
// thresholdDeg from vertical. Display, picking and export then use the turned
// design (plus fins). on = false goes back to the design view.
void designPrintView(bool on, const double rot[9], double thresholdDeg, Model& out, Model& overhangs, PrintInfo& info);

// Suggests how to turn the design for printing: tries each axis and each big
// flat face facing down, and picks the least overhang (then the most bed
// contact, then the lowest height). rot gets the turn (3x3 row-major, world ->
// print); returns false if there's nothing to turn. overhangArea: mm^2 left.
bool designPrintSuggest(double thresholdDeg, double rot[9], double& overhangArea);

struct SupportSettings {
    double thickness = 0.8;     // fin wall
    double gap = 0.3;           // between fin top and part, bridged by teeth
    double spacing = 5;         // between fins
    double toothWidth = 1.0;    // along the fin
    double toothSpacing = 3;
    double padHeight = 0.6;     // feet on the bed (0 = none)
    double padWidth = 4;
    double minArea = 2;         // smaller overhangs are left alone, mm^2
    double toothThickness = 0;  // across the fin (0 = as thick as the fin)
    double teethPerFin = 0;     // a set number of teeth per fin (0 = every toothSpacing)
    int shape = 0;              // 0 wall (stands on the bed), 1 triangle (hangs from a side wall where it can)
    double triangleAngle = 45;  // triangle's sloping edge, degrees from vertical
    std::vector<double> only;   // x, y, z points (print coordinates) of tapped overhangs; empty = all
};

// Builds support fins for the current print view. "" or an error.
std::string designPrintSupports(const SupportSettings& settings, Model& supports);
void designPrintClearSupports();

// Volume of a component's bodies, mm^3.
double designComponentVolume(int componentId);

// Steps back one committed change. False when there's nothing to undo.
bool designUndo(Model& out);

// A number for "now" in the undo history; designUndoTo(mark) goes back to it.
long designUndoMark();
// Returns 0 if nothing in the engine changed since the mark, 1 if it went back
// (out = the model), -1 if that point is no longer in the history.
int designUndoTo(long mark, Model& out);

// ---- Sketch solving ----
//
// The sketch itself lives in Kotlin; this just solves it. Geometry is a flat
// list of numbers (params): a point is two entries (x then y), a circle
// radius is one. Each constraint is 5 ints: {type, a, b, c, d}, where a..d
// are param indices (of a point's x, or of a radius), plus one value.
// An arc is a centre, two end points and a radius param, tied together by
// two PointOnCircle constraints (it runs anticlockwise from start to end).
enum class SketchConstraint : int {
    Coincident = 1,  // points a, b
    Horizontal = 2,  // points a, b
    Vertical = 3,    // points a, b
    Distance = 4,    // points a, b, value mm
    Angle = 5,       // line a->b against +X, value radians
    Radius = 6,      // centre point a, radius param b, value mm
    FixX = 7,        // point a, value mm
    FixY = 8,        // point a, value mm
    PointOnCircle = 9,   // point a on the circle with centre b, radius param c
    Parallel = 10,       // line a-b parallel to line c-d
    Perpendicular = 11,  // line a-b perpendicular to line c-d
    EqualLength = 12,    // line a-b as long as line c-d
    EqualRadius = 13,    // radius params a and b equal
    Tangent = 14,        // line a-b tangent to the circle with centre c, radius param d
    PointOnLine = 15,    // point a on the (endless) line b-c
    Midpoint = 16,       // point a halfway between points b and c
    PointLineDistance = 17,  // point a from line b-c, value mm
    DistanceX = 18,  // b.x - a.x = value mm (horizontal distance)
    DistanceY = 19,  // b.y - a.y = value mm (vertical distance)
    LineAngle = 20,  // angle from line a-b to line c-d, value radians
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
