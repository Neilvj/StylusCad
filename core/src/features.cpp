// Selection, measuring and the solid features that work on existing bodies:
// fillet, chamfer, shell, hole and pattern.
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <limits>
#include <string>
#include <vector>

#include <BRepAdaptor_Curve.hxx>
#include <BRepAdaptor_Surface.hxx>
#include <BRepAlgoAPI_Cut.hxx>
#include <BRepAlgoAPI_Fuse.hxx>
#include <BRepBndLib.hxx>
#include <BRepBuilderAPI_MakeVertex.hxx>
#include <BRepBuilderAPI_Transform.hxx>
#include <BRepExtrema_DistShapeShape.hxx>
#include <BRepFilletAPI_MakeChamfer.hxx>
#include <BRepFilletAPI_MakeFillet.hxx>
#include <BRepGProp.hxx>
#include <BRepOffsetAPI_MakeOffsetShape.hxx>
#include <BRepOffsetAPI_MakeThickSolid.hxx>
#include <BRepOffsetAPI_DraftAngle.hxx>
#include <BRepPrimAPI_MakeBox.hxx>
#include <BRepPrimAPI_MakePrism.hxx>
#include <BRepAlgoAPI_Common.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <gp_Trsf.hxx>
#include <BRepTools.hxx>
#include <BRepPrimAPI_MakeCylinder.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <Bnd_Box.hxx>
#include <GCPnts_AbscissaPoint.hxx>
#include <GCPnts_TangentialDeflection.hxx>
#include <GProp_GProps.hxx>
#include <IntCurvesFace_ShapeIntersector.hxx>
#include <Precision.hxx>
#include <Standard_Failure.hxx>
#include <TopExp.hxx>
#include <TopExp_Explorer.hxx>
#include <TopLoc_Location.hxx>
#include <TopTools_IndexedMapOfShape.hxx>
#include <TopTools_ListOfShape.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Edge.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Solid.hxx>
#include <TopoDS_Vertex.hxx>
#include <gp_Ax1.hxx>
#include <gp_Ax2.hxx>
#include <gp_Lin.hxx>
#include <gp_Pln.hxx>

#include "design_state.h"
#include "scad/core.h"

namespace scad {
namespace {

std::string fmt(double v) {
    char buf[32];
    std::snprintf(buf, sizeof buf, "%.2f", v);
    std::string s(buf);
    while (!s.empty() && s.back() == '0') s.pop_back();
    if (!s.empty() && s.back() == '.') s.pop_back();
    if (s == "-0") s = "0";
    return s;
}

double diagonal(const TopoDS_Shape& s) {
    Bnd_Box box;
    BRepBndLib::Add(s, box);
    if (box.IsVoid()) return 1.0;
    return std::sqrt(box.SquareExtent());
}

TopAbs_ShapeEnum topoKind(RefKind k) {
    switch (k) {
        case RefKind::Edge: return TopAbs_EDGE;
        case RefKind::Vertex: return TopAbs_VERTEX;
        default: return TopAbs_FACE;
    }
}

// The face/edge/corner of `shape` nearest to the ref's point, if close enough.
TopoDS_Shape resolve(const TopoDS_Shape& shape, const Ref& ref) {
    if (shape.IsNull()) return {};
    const gp_Pnt p(ref.point[0], ref.point[1], ref.point[2]);
    const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(p).Vertex();
    TopTools_IndexedMapOfShape map;
    TopExp::MapShapes(shape, topoKind(ref.kind), map);
    // Far enough to survive small upstream edits, close enough not to jump around.
    const double limit = std::max(0.05, diagonal(shape) * 0.2);
    double best = limit;
    TopoDS_Shape found;
    for (int i = 1; i <= map.Extent(); ++i) {
        double d;
        if (ref.kind == RefKind::Vertex) {
            d = BRep_Tool::Pnt(TopoDS::Vertex(map(i))).Distance(p);
        } else {
            BRepExtrema_DistShapeShape dist(probe, map(i));
            if (!dist.IsDone()) continue;
            d = dist.Value();
        }
        if (d < best) { best = d; found = map(i); }
    }
    return found;
}

std::vector<TopoDS_Solid> solidsOf(const TopoDS_Shape& shape) {
    std::vector<TopoDS_Solid> out;
    for (TopExp_Explorer it(shape, TopAbs_SOLID); it.More(); it.Next()) out.push_back(TopoDS::Solid(it.Current()));
    return out;
}

bool contains(const TopoDS_Shape& solid, const TopoDS_Shape& sub) {
    TopTools_IndexedMapOfShape map;
    TopExp::MapShapes(solid, sub.ShapeType(), map);
    return map.Contains(sub);
}

TopoDS_Shape assemble(const std::vector<TopoDS_Shape>& solids) {
    if (solids.size() == 1) return solids.front();
    BRep_Builder b;
    TopoDS_Compound c;
    b.MakeCompound(c);
    for (const auto& s : solids) b.Add(c, s);
    return c;
}

// Runs `op` on every solid that holds at least one of `subs`; the others stay.
std::string perSolid(TopoDS_Shape& shape, const std::vector<TopoDS_Shape>& subs,
                     const std::function<std::string(const TopoDS_Solid&, const std::vector<TopoDS_Shape>&,
                                                     TopoDS_Shape&)>& op) {
    std::vector<TopoDS_Shape> result;
    for (const TopoDS_Solid& solid : solidsOf(shape)) {
        std::vector<TopoDS_Shape> mine;
        for (const auto& s : subs) if (contains(solid, s)) mine.push_back(s);
        if (mine.empty()) { result.push_back(solid); continue; }
        TopoDS_Shape changed;
        if (std::string e = op(solid, mine, changed); !e.empty()) return e;
        for (TopExp_Explorer it(changed, TopAbs_SOLID); it.More(); it.Next()) result.push_back(it.Current());
    }
    if (result.empty()) return "The result is empty.";
    shape = assemble(result);
    return {};
}

std::string resolveAll(const TopoDS_Shape& shape, const std::vector<Ref>& refs, std::vector<TopoDS_Shape>& out,
                       const char* what) {
    for (const Ref& r : refs) {
        TopoDS_Shape s = resolve(shape, r);
        if (s.IsNull()) return std::string("One of the selected ") + what + " couldn't be found any more.";
        out.push_back(s);
    }
    return {};
}

template <typename F>
std::string guarded(F&& f) {
    try {
        return f();
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

// Outward normal of a face at a point.
gp_Dir faceNormal(const TopoDS_Face& face, const gp_Pnt& near) {
    BRepAdaptor_Surface surface(face);
    double u = 0, v = 0;
    {
        // Project to get u, v.
        BRepExtrema_DistShapeShape d(BRepBuilderAPI_MakeVertex(near).Vertex(), face);
        if (d.IsDone() && d.NbSolution() > 0 && d.SupportTypeShape2(1) == BRepExtrema_IsInFace) d.ParOnFaceS2(1, u, v);
        else { u = (surface.FirstUParameter() + surface.LastUParameter()) / 2; v = (surface.FirstVParameter() + surface.LastVParameter()) / 2; }
    }
    gp_Pnt p;
    gp_Vec du, dv;
    surface.D1(u, v, p, du, dv);
    gp_Vec n = du.Crossed(dv);
    gp_Dir dir = n.Magnitude() > 1e-12 ? gp_Dir(n) : gp_Dir(0, 0, 1);
    if (face.Orientation() == TopAbs_REVERSED) dir.Reverse();
    return dir;
}

void put(double dst[3], const gp_XYZ& v) {
    dst[0] = v.X(); dst[1] = v.Y(); dst[2] = v.Z();
}

// A direction a selection points along: a flat face's normal or a straight edge.
bool directionOf(const TopoDS_Shape& s, gp_Dir& d, bool& isPlane) {
    if (s.ShapeType() == TopAbs_FACE) {
        BRepAdaptor_Surface surface(TopoDS::Face(s));
        if (surface.GetType() != GeomAbs_Plane) return false;
        d = surface.Plane().Axis().Direction();
        isPlane = true;
        return true;
    }
    if (s.ShapeType() == TopAbs_EDGE) {
        BRepAdaptor_Curve curve(TopoDS::Edge(s));
        if (curve.GetType() != GeomAbs_Line) return false;
        d = curve.Line().Direction();
        isPlane = false;
        return true;
    }
    return false;
}

}  // namespace

// ---- Selection ----

SelectResult designSelect(const double origin[3], const double direction[3], double toleranceMm, int kinds) {
    std::lock_guard lock(detail::designMutex());
    SelectResult r;
    try {
        const gp_Lin ray(gp_Pnt(origin[0], origin[1], origin[2]), gp_Dir(direction[0], direction[1], direction[2]));
        double best = std::numeric_limits<double>::max();
        TopoDS_Face hitFace;
        gp_Pnt hit;
        gp_Trsf placement;
        int id = 0;
        for (const detail::PlacedComponent& c : detail::designPlacedComponents()) {
            IntCurvesFace_ShapeIntersector inter;
            inter.Load(c.shape, Precision::Confusion());
            inter.Perform(ray, 0, std::numeric_limits<double>::max());
            if (!inter.IsDone()) continue;
            for (int i = 1; i <= inter.NbPnt(); ++i) {
                if (inter.WParameter(i) < best) {
                    best = inter.WParameter(i);
                    hitFace = inter.Face(i);
                    hit = inter.Pnt(i);
                    id = c.id;
                    placement = c.placement;
                }
            }
        }
        if (id == 0) return r;

        const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(hit).Vertex();
        const bool wantFace = kinds & 1, wantEdge = kinds & 2, wantVertex = kinds & 4;
        // Without faces, the nearest edge/corner of the tapped face counts at any distance.
        const double tol = wantFace ? toleranceMm : std::numeric_limits<double>::max();

        gp_Pnt chosen = hit;
        RefKind kind = RefKind::Face;
        bool found = false;
        if (wantVertex) {
            double d0 = wantEdge ? toleranceMm : tol;
            for (TopExp_Explorer it(hitFace, TopAbs_VERTEX); it.More(); it.Next()) {
                const gp_Pnt v = BRep_Tool::Pnt(TopoDS::Vertex(it.Current()));
                if (v.Distance(hit) < d0) { d0 = v.Distance(hit); chosen = v; kind = RefKind::Vertex; found = true; }
            }
        }
        if (!found && wantEdge) {
            double d0 = tol;
            for (TopExp_Explorer it(hitFace, TopAbs_EDGE); it.More(); it.Next()) {
                BRepExtrema_DistShapeShape d(probe, it.Current());
                if (d.IsDone() && d.NbSolution() > 0 && d.Value() < d0) {
                    d0 = d.Value();
                    chosen = d.PointOnShape2(1);
                    kind = RefKind::Edge;
                    found = true;
                }
            }
        }
        if (!found && !wantFace) return r;

        const gp_Trsf toLocal = placement.Inverted();
        r.found = true;
        r.ref.componentId = id;
        r.ref.kind = kind;
        put(r.world, chosen.XYZ());
        put(r.ref.point, chosen.Transformed(toLocal).XYZ());

        // The tapped face as a sketch plane (component coordinates).
        gp_Dir nWorld = faceNormal(hitFace, hit);
        gp_Dir n = nWorld.Transformed(toLocal);
        put(r.normal, n.XYZ());
        BRepAdaptor_Surface surface(hitFace);
        if (kind == RefKind::Face && surface.GetType() == GeomAbs_Plane) {
            r.planar = true;
            const gp_Pnt onPlane = hit.Transformed(toLocal);
            // Origin: the component origin dropped onto the plane.
            const double dist = gp_Vec(onPlane.XYZ()).Dot(gp_Vec(n));
            const gp_Pnt o(gp_Vec(n).Multiplied(dist).XYZ());
            const gp_Vec ref = std::abs(n.X()) < 0.9 ? gp_Vec(1, 0, 0) : gp_Vec(0, 1, 0);
            const gp_Dir u(ref - gp_Vec(n) * ref.Dot(gp_Vec(n)));
            const gp_Dir v(gp_Vec(n).Crossed(gp_Vec(u)));
            put(r.plane.o, o.XYZ());
            put(r.plane.u, u.XYZ());
            put(r.plane.v, v.XYZ());
        }
    } catch (const Standard_Failure&) {
        r.found = false;
    }
    return r;
}

std::vector<float> designRefOutline(const Ref& ref) {
    std::lock_guard lock(detail::designMutex());
    std::vector<float> out;
    try {
        TopoDS_Shape local;
        gp_Trsf placement;
        if (!detail::designComponentShape(ref.componentId, local, placement)) return out;
        const TopoDS_Shape s = resolve(local, ref);
        if (s.IsNull()) return out;
        const double size = diagonal(local);
        auto addEdge = [&](const TopoDS_Edge& e) {
            BRepAdaptor_Curve curve(e);
            GCPnts_TangentialDeflection points(curve, 0.1, size * 0.002);
            for (int i = 1; i < points.NbPoints(); ++i) {
                const gp_Pnt a = points.Value(i).Transformed(placement);
                const gp_Pnt b = points.Value(i + 1).Transformed(placement);
                out.insert(out.end(), {float(a.X()), float(a.Y()), float(a.Z()), float(b.X()), float(b.Y()), float(b.Z())});
            }
        };
        if (s.ShapeType() == TopAbs_VERTEX) {
            const gp_Pnt p = BRep_Tool::Pnt(TopoDS::Vertex(s)).Transformed(placement);
            const float r = float(size * 0.015);
            for (int k = 0; k < 3; ++k) {
                float a[3] = {float(p.X()), float(p.Y()), float(p.Z())};
                float b[3] = {a[0], a[1], a[2]};
                a[k] -= r; b[k] += r;
                out.insert(out.end(), {a[0], a[1], a[2], b[0], b[1], b[2]});
            }
        } else if (s.ShapeType() == TopAbs_EDGE) {
            addEdge(TopoDS::Edge(s));
        } else {
            for (TopExp_Explorer it(s, TopAbs_EDGE); it.More(); it.Next()) addEdge(TopoDS::Edge(it.Current()));
        }
    } catch (const Standard_Failure&) {
    }
    return out;
}

Measurement designMeasure(const std::vector<Ref>& refs) {
    std::lock_guard lock(detail::designMutex());
    Measurement m;
    try {
        std::vector<TopoDS_Shape> world;
        for (const Ref& r : refs) {
            TopoDS_Shape local;
            gp_Trsf placement;
            if (!detail::designComponentShape(r.componentId, local, placement)) continue;
            TopoDS_Shape s = resolve(local, r);
            if (!s.IsNull()) world.push_back(s.Moved(TopLoc_Location(placement)));
        }
        if (world.empty()) { m.text = "Tap a face, edge or corner."; return m; }

        if (world.size() == 1) {
            const TopoDS_Shape& s = world[0];
            if (s.ShapeType() == TopAbs_VERTEX) {
                const gp_Pnt p = BRep_Tool::Pnt(TopoDS::Vertex(s));
                m.text = "Corner\nX " + fmt(p.X()) + "  Y " + fmt(p.Y()) + "  Z " + fmt(p.Z()) + " mm";
            } else if (s.ShapeType() == TopAbs_EDGE) {
                BRepAdaptor_Curve curve(TopoDS::Edge(s));
                const double length = GCPnts_AbscissaPoint::Length(curve);
                if (curve.GetType() == GeomAbs_Circle) {
                    const double r = curve.Circle().Radius();
                    m.text = "Round edge\nRadius " + fmt(r) + " mm  ·  Ø " + fmt(2 * r) + " mm\nLength " + fmt(length) + " mm";
                } else {
                    m.text = std::string(curve.GetType() == GeomAbs_Line ? "Straight edge" : "Edge") + "\nLength " + fmt(length) + " mm";
                }
            } else {
                GProp_GProps props;
                BRepGProp::SurfaceProperties(s, props);
                BRepAdaptor_Surface surface(TopoDS::Face(s));
                std::string head = "Face";
                if (surface.GetType() == GeomAbs_Plane) head = "Flat face";
                else if (surface.GetType() == GeomAbs_Cylinder) {
                    const double r = surface.Cylinder().Radius();
                    head = "Round face\nRadius " + fmt(r) + " mm  ·  Ø " + fmt(2 * r) + " mm";
                }
                m.text = head + "\nArea " + fmt(props.Mass()) + " mm²";
            }
            return m;
        }

        BRepExtrema_DistShapeShape dist(world[0], world[1]);
        if (!dist.IsDone() || dist.NbSolution() == 0) { m.text = "Those can't be measured."; return m; }
        const gp_Pnt a = dist.PointOnShape1(1), b = dist.PointOnShape2(1);
        put(m.from, a.XYZ());
        put(m.to, b.XYZ());
        m.hasLine = dist.Value() > 1e-6;
        m.text = "Distance " + fmt(dist.Value()) + " mm\nΔX " + fmt(b.X() - a.X()) + "  ΔY " + fmt(b.Y() - a.Y()) +
                 "  ΔZ " + fmt(b.Z() - a.Z()) + " mm";
        gp_Dir d1, d2;
        bool p1 = false, p2 = false;
        if (directionOf(world[0], d1, p1) && directionOf(world[1], d2, p2)) {
            double angle = d1.Angle(d2) * 180.0 / M_PI;
            if (p1 != p2) angle = std::abs(90.0 - angle);  // edge against a face: angle to the face itself
            angle = std::min(angle, 180.0 - angle);
            m.text += "\nAngle " + fmt(angle) + "°";
            if (angle < 0.01) m.text += " (parallel)";
        }
    } catch (const Standard_Failure& e) {
        m.text = std::string("Measure failed: ") + e.GetMessageString();
    }
    return m;
}

double designComponentVolume(int componentId) {
    std::lock_guard lock(detail::designMutex());
    TopoDS_Shape local;
    gp_Trsf placement;
    if (!detail::designComponentShape(componentId, local, placement) || local.IsNull()) return 0;
    GProp_GProps props;
    BRepGProp::VolumeProperties(local, props);
    return props.Mass();
}

// ---- Features ----

/**
 * When a fillet or chamfer fails: finds the largest size that works for these
 * edges, or the edges that can't be done at all, and says what to try.
 */
template <class Attempt>
std::string edgeAdvice(double size, const std::vector<TopoDS_Shape>& edges, Attempt attempt, const char* what, const char* sizeWord) {
    double lo = 0, hi = size;
    for (int k = 0; k < 7; ++k) { const double mid = (lo + hi) / 2; if (attempt(mid, edges, nullptr)) lo = mid; else hi = mid; }
    char buf[256];
    if (lo > size * 0.02) {
        std::snprintf(buf, sizeof buf, "The %s couldn't be made at that %s. About %.2f mm or less works for these edges.", what, sizeWord, lo * 0.95);
        return buf;
    }
    int bad = 0;
    for (const auto& e : edges) if (!attempt(size * 0.25, std::vector<TopoDS_Shape>{e}, nullptr)) ++bad;
    if (edges.size() > 1 && bad > 0 && bad < int(edges.size())) {
        std::snprintf(buf, sizeof buf, "%d of the %d edges can't take a %s here. Tap them again to drop them, or do them separately.", bad, int(edges.size()), what);
        return buf;
    }
    std::snprintf(buf, sizeof buf, "These edges can't take a %s (they may be too short or meet at an awkward angle). Try a %s, or round the neighbouring edges first.",
                  what, std::string(what) == "fillet" ? "chamfer" : "fillet");
    return buf;
}

std::string designFillet(int componentId, const std::vector<Ref>& edges, double radiusMm, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (edges.empty()) return "Tap the edges to round.";
    if (radiusMm <= 0) return "Use a radius above zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Shape> found;
            if (std::string e = resolveAll(shape, edges, found, "edges"); !e.empty()) return e;
            return perSolid(shape, found, [&](const TopoDS_Solid& solid, const std::vector<TopoDS_Shape>& mine,
                                              TopoDS_Shape& result) -> std::string {
                auto attempt = [&](double r, const std::vector<TopoDS_Shape>& list, TopoDS_Shape* keep) {
                    try {
                        BRepFilletAPI_MakeFillet mk(solid);
                        for (const auto& e : list) mk.Add(r, TopoDS::Edge(e));
                        mk.Build();
                        if (!mk.IsDone() || !BRepCheck_Analyzer(mk.Shape()).IsValid()) return false;
                        if (keep) *keep = mk.Shape();
                        return true;
                    } catch (const Standard_Failure&) { return false; }
                };
                if (attempt(radiusMm, mine, &result)) return {};
                return edgeAdvice(radiusMm, mine, attempt, "fillet", "radius");
            });
        });
    }, commit, out);
}

std::string designChamfer(int componentId, const std::vector<Ref>& edges, double distanceMm, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (edges.empty()) return "Tap the edges to chamfer.";
    if (distanceMm <= 0) return "Use a distance above zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Shape> found;
            if (std::string e = resolveAll(shape, edges, found, "edges"); !e.empty()) return e;
            return perSolid(shape, found, [&](const TopoDS_Solid& solid, const std::vector<TopoDS_Shape>& mine,
                                              TopoDS_Shape& result) -> std::string {
                auto attempt = [&](double d, const std::vector<TopoDS_Shape>& list, TopoDS_Shape* keep) {
                    try {
                        BRepFilletAPI_MakeChamfer mk(solid);
                        for (const auto& e : list) mk.Add(d, TopoDS::Edge(e));
                        mk.Build();
                        if (!mk.IsDone() || !BRepCheck_Analyzer(mk.Shape()).IsValid()) return false;
                        if (keep) *keep = mk.Shape();
                        return true;
                    } catch (const Standard_Failure&) { return false; }
                };
                if (attempt(distanceMm, mine, &result)) return {};
                return edgeAdvice(distanceMm, mine, attempt, "chamfer", "distance");
            });
        });
    }, commit, out);
}

std::string designShell(int componentId, const std::vector<Ref>& faces, double thicknessMm, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (thicknessMm <= 0) return "Use a wall thickness above zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Shape> found;
            if (std::string e = resolveAll(shape, faces, found, "faces"); !e.empty()) return e;
            if (found.empty()) {
                // A closed hollow: cut an inward offset of every solid.
                std::vector<TopoDS_Shape> result;
                for (const TopoDS_Solid& solid : solidsOf(shape)) {
                    BRepOffsetAPI_MakeOffsetShape offset;
                    offset.PerformByJoin(solid, -thicknessMm, 1e-3);
                    if (!offset.IsDone()) return "The shell couldn't be made. Try a thinner wall.";
                    BRepAlgoAPI_Cut cut(solid, offset.Shape());
                    if (!cut.IsDone()) return "The shell couldn't be made. Try a thinner wall.";
                    for (TopExp_Explorer it(cut.Shape(), TopAbs_SOLID); it.More(); it.Next()) result.push_back(it.Current());
                }
                if (result.empty()) return "The result is empty.";
                shape = assemble(result);
                return {};
            }
            return perSolid(shape, found, [&](const TopoDS_Solid& solid, const std::vector<TopoDS_Shape>& mine,
                                              TopoDS_Shape& result) -> std::string {
                TopTools_ListOfShape remove;
                for (const auto& f : mine) remove.Append(f);
                BRepOffsetAPI_MakeThickSolid mk;
                mk.MakeThickSolidByJoin(solid, remove, -thicknessMm, 1e-3);
                if (!mk.IsDone()) return "The shell couldn't be made. Try a thinner wall.";
                result = mk.Shape();
                return {};
            });
        });
    }, commit, out);
}

std::string designHole(int componentId, const double point[3], const double normal[3], double diameterMm,
                       double depthMm, double counterboreDiameterMm, double counterboreDepthMm, bool commit,
                       Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (diameterMm <= 0) return "Use a diameter above zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            const gp_Vec nv(normal[0], normal[1], normal[2]);
            if (nv.Magnitude() < 1e-12) return "Tap a face for the hole.";
            const gp_Dir n(nv);
            const gp_Pnt p(point[0], point[1], point[2]);
            const double lead = 0.05;  // start just outside the face
            const double depth = depthMm > 0 ? depthMm : diagonal(shape) * 2;
            const gp_Pnt start = p.Translated(gp_Vec(n) * lead);
            const gp_Ax2 axis(start, n.Reversed());
            TopoDS_Shape tool = BRepPrimAPI_MakeCylinder(axis, diameterMm / 2, depth + lead).Shape();
            if (counterboreDiameterMm > diameterMm && counterboreDepthMm > 0) {
                const TopoDS_Shape bore = BRepPrimAPI_MakeCylinder(axis, counterboreDiameterMm / 2, counterboreDepthMm + lead).Shape();
                BRepAlgoAPI_Fuse fuse(tool, bore);
                if (!fuse.IsDone()) return "The counterbore couldn't be made.";
                tool = fuse.Shape();
            }
            BRepAlgoAPI_Cut cut(shape, tool);
            if (!cut.IsDone()) return "The hole couldn't be cut.";
            shape = cut.Shape();
            return {};
        });
    }, commit, out);
}

std::string designPattern(int componentId, const Ref& body, int kind, int axis, int count, double spacing, bool join,
                          bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (count < 2) return "Use a count of 2 or more.";
    if (count > 200) return "Use a count of 200 or fewer.";
    if (kind == 0 && std::abs(spacing) < 1e-9) return "Use a spacing other than zero.";
    if (kind == 1 && std::abs(spacing) < 1e-9) return "Use an angle other than zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            const gp_Pnt p(body.point[0], body.point[1], body.point[2]);
            const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(p).Vertex();
            std::vector<TopoDS_Solid> solids = solidsOf(shape);
            int pick = -1;
            double best = std::numeric_limits<double>::max();
            for (std::size_t i = 0; i < solids.size(); ++i) {
                BRepExtrema_DistShapeShape d(probe, solids[i]);
                if (d.IsDone() && d.Value() < best) { best = d.Value(); pick = int(i); }
            }
            if (pick < 0) return "Tap the body to copy.";
            const gp_Dir dir = axis == 0 ? gp_Dir(1, 0, 0) : axis == 1 ? gp_Dir(0, 1, 0) : gp_Dir(0, 0, 1);
            const double step = kind == 0 ? spacing
                                          : (std::abs(std::abs(spacing) - 360.0) < 1e-6 ? spacing / count : spacing / (count - 1));

            TopoDS_Shape grown = solids[std::size_t(pick)];
            std::vector<TopoDS_Shape> result;
            for (std::size_t i = 0; i < solids.size(); ++i) if (int(i) != pick) result.push_back(solids[i]);
            std::vector<TopoDS_Shape> copies{grown};
            for (int i = 1; i < count; ++i) {
                gp_Trsf t;
                if (kind == 0) t.SetTranslation(gp_Vec(dir) * (step * i));
                else t.SetRotation(gp_Ax1(gp_Pnt(0, 0, 0), dir), step * i * M_PI / 180.0);
                copies.push_back(BRepBuilderAPI_Transform(solids[std::size_t(pick)], t, Standard_True).Shape());
            }
            if (join) {
                for (std::size_t i = 1; i < copies.size(); ++i) {
                    BRepAlgoAPI_Fuse fuse(grown, copies[i]);
                    if (!fuse.IsDone()) return "The copies couldn't be joined.";
                    grown = fuse.Shape();
                }
                for (TopExp_Explorer it(grown, TopAbs_SOLID); it.More(); it.Next()) result.push_back(it.Current());
            } else {
                result.insert(result.end(), copies.begin(), copies.end());
            }
            shape = assemble(result);
            return {};
        });
    }, commit, out);
}

std::string designProject(int sketchComponentId, const SketchFrame& frame, const Ref& ref, std::vector<double>& out) {
    std::lock_guard lock(detail::designMutex());
    return guarded([&]() -> std::string {
        TopoDS_Shape local, dummy;
        gp_Trsf refPlace, sketchPlace;
        if (!detail::designComponentShape(ref.componentId, local, refPlace)) return "That part isn't there.";
        if (!detail::designComponentShape(sketchComponentId, dummy, sketchPlace)) sketchPlace = gp_Trsf();
        const TopoDS_Shape s = resolve(local, ref);
        if (s.IsNull()) return "Tap an edge, face or corner of a part.";
        const gp_Trsf toSketch = sketchPlace.Inverted() * refPlace;
        const gp_Pnt o(frame.o[0], frame.o[1], frame.o[2]);
        const gp_Vec u(frame.u[0], frame.u[1], frame.u[2]), v(frame.v[0], frame.v[1], frame.v[2]);
        const gp_Vec n = u.Crossed(v).Normalized();
        auto uv = [&](const gp_Pnt& p) {
            const gp_Vec d(o, p.Transformed(toSketch));
            return std::pair<double, double>(d.Dot(u), d.Dot(v));
        };
        auto put2 = [&](const gp_Pnt& p) { auto [a, b] = uv(p); out.push_back(a); out.push_back(b); };

        if (s.ShapeType() == TopAbs_VERTEX) {
            out.push_back(3);
            put2(BRep_Tool::Pnt(TopoDS::Vertex(s)));
            return {};
        }
        auto addEdge = [&](const TopoDS_Edge& e) {
            BRepAdaptor_Curve c(e);
            const double f = c.FirstParameter(), l = c.LastParameter();
            if (c.GetType() == GeomAbs_Line) {
                out.push_back(0); put2(c.Value(f)); put2(c.Value(l));
                return;
            }
            if (c.GetType() == GeomAbs_Circle) {
                const gp_Circ circ = c.Circle();
                const gp_Dir axis = circ.Axis().Direction().Transformed(toSketch);
                if (std::abs(gp_Vec(axis).Dot(n)) > 0.9999) {
                    if (BRep_Tool::IsClosed(e) || std::abs(l - f - 2 * M_PI) < 1e-9) {
                        out.push_back(1); put2(circ.Location()); out.push_back(circ.Radius());
                    } else {
                        out.push_back(2); put2(c.Value(f)); put2(c.Value((f + l) / 2)); put2(c.Value(l));
                    }
                    return;
                }
            }
            // Anything else: short straight pieces.
            const int n0 = 24;
            for (int i = 0; i < n0; ++i) {
                out.push_back(0);
                put2(c.Value(f + (l - f) * i / n0));
                put2(c.Value(f + (l - f) * (i + 1) / n0));
            }
        };
        if (s.ShapeType() == TopAbs_EDGE) addEdge(TopoDS::Edge(s));
        else for (TopExp_Explorer it(s, TopAbs_EDGE); it.More(); it.Next()) addEdge(TopoDS::Edge(it.Current()));
        return {};
    });
}

std::string designDraft(int componentId, const std::vector<Ref>& faces, int axis, double angleDeg, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (faces.empty()) return "Tap the faces to tilt.";
    if (std::abs(angleDeg) < 1e-6 || std::abs(angleDeg) >= 89) return "Use an angle between 0 and 89 degrees.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Shape> found;
            if (std::string e = resolveAll(shape, faces, found, "faces"); !e.empty()) return e;
            const gp_Dir dir = axis == 0 ? gp_Dir(1, 0, 0) : axis == 1 ? gp_Dir(0, 1, 0) : gp_Dir(0, 0, 1);
            return perSolid(shape, found, [&](const TopoDS_Solid& solid, const std::vector<TopoDS_Shape>& mine,
                                              TopoDS_Shape& result) -> std::string {
                Bnd_Box box;
                BRepBndLib::Add(solid, box);
                double x0, y0, z0, x1, y1, z1;
                box.Get(x0, y0, z0, x1, y1, z1);
                const gp_Pnt base(axis == 0 ? x0 : 0, axis == 1 ? y0 : 0, axis == 2 ? z0 : 0);
                const gp_Pln neutral(base, dir);
                BRepOffsetAPI_DraftAngle mk(solid);
                for (const auto& f : mine) {
                    mk.Add(TopoDS::Face(f), dir, angleDeg * M_PI / 180.0, neutral);
                    if (!mk.AddDone()) return "One of the faces can't be tilted that way (it must run along the pull direction).";
                }
                mk.Build();
                if (!mk.IsDone()) return "The draft couldn't be made.";
                result = mk.Shape();
                return {};
            });
        });
    }, commit, out);
}

std::string designPressPull(int componentId, const Ref& face, double distanceMm, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    if (std::abs(distanceMm) < 1e-9) return "Use a distance other than zero.";
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            const TopoDS_Shape s = resolve(shape, face);
            if (s.IsNull() || s.ShapeType() != TopAbs_FACE) return "Tap a flat face.";
            const TopoDS_Face f = TopoDS::Face(s);
            BRepAdaptor_Surface surface(f);
            if (surface.GetType() != GeomAbs_Plane) return "Press/pull works on flat faces.";
            const gp_Dir n = faceNormal(f, gp_Pnt(face.point[0], face.point[1], face.point[2]));
            BRepPrimAPI_MakePrism prism(f, gp_Vec(n) * distanceMm);
            if (!prism.IsDone()) return "The face couldn't be moved.";
            if (distanceMm > 0) {
                BRepAlgoAPI_Fuse op(shape, prism.Shape());
                if (!op.IsDone()) return "The face couldn't be pulled.";
                shape = op.Shape();
            } else {
                BRepAlgoAPI_Cut op(shape, prism.Shape());
                if (!op.IsDone()) return "The face couldn't be pushed.";
                shape = op.Shape();
            }
            return {};
        });
    }, commit, out);
}

std::string designMirror(int componentId, const Ref& body, const SketchFrame& plane, bool join, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Solid> solids = solidsOf(shape);
            const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(gp_Pnt(body.point[0], body.point[1], body.point[2])).Vertex();
            int pick = -1;
            double best = 1e300;
            for (std::size_t i = 0; i < solids.size(); ++i) {
                BRepExtrema_DistShapeShape d(probe, solids[i]);
                if (d.IsDone() && d.Value() < best) { best = d.Value(); pick = int(i); }
            }
            if (pick < 0) return "Tap the body to mirror.";
            const gp_Vec u(plane.u[0], plane.u[1], plane.u[2]), v(plane.v[0], plane.v[1], plane.v[2]);
            if (u.Crossed(v).Magnitude() < 1e-12) return "Pick a plane to mirror through.";
            gp_Trsf t;
            t.SetMirror(gp_Ax2(gp_Pnt(plane.o[0], plane.o[1], plane.o[2]), gp_Dir(u.Crossed(v)), gp_Dir(u)));
            const TopoDS_Shape mirrored = BRepBuilderAPI_Transform(solids[std::size_t(pick)], t, Standard_True).Shape();
            std::vector<TopoDS_Shape> result;
            for (std::size_t i = 0; i < solids.size(); ++i) if (!join || int(i) != pick) result.push_back(solids[i]);
            if (join) {
                BRepAlgoAPI_Fuse fuse(solids[std::size_t(pick)], mirrored);
                if (!fuse.IsDone()) return "The mirror couldn't be joined. Try it as a new body.";
                for (const auto& p : solidsOf(fuse.Shape())) result.push_back(p);
            } else {
                result.push_back(mirrored);
            }
            shape = assemble(result);
            return {};
        });
    }, commit, out);
}

std::string designSplit(int componentId, const Ref& body, const SketchFrame& plane, bool commit, Model& out) {
    std::lock_guard lock(detail::designMutex());
    return detail::designModifyComponent(componentId, [&](TopoDS_Shape& shape) {
        return guarded([&]() -> std::string {
            std::vector<TopoDS_Solid> solids = solidsOf(shape);
            const TopoDS_Vertex probe = BRepBuilderAPI_MakeVertex(gp_Pnt(body.point[0], body.point[1], body.point[2])).Vertex();
            int pick = -1;
            double best = 1e300;
            for (std::size_t i = 0; i < solids.size(); ++i) {
                BRepExtrema_DistShapeShape d(probe, solids[i]);
                if (d.IsDone() && d.Value() < best) { best = d.Value(); pick = int(i); }
            }
            if (pick < 0) return "Tap the body to split.";
            const TopoDS_Solid& solid = solids[std::size_t(pick)];
            const gp_Vec u(plane.u[0], plane.u[1], plane.u[2]), v(plane.v[0], plane.v[1], plane.v[2]);
            if (u.Crossed(v).Magnitude() < 1e-12) return "Pick a plane to split with.";
            const gp_Dir du(u), dn(u.Crossed(v));
            const gp_Dir dv(gp_Vec(dn).Crossed(gp_Vec(du)));
            const double D = diagonal(shape) * 2 + 10;
            const gp_Pnt o(plane.o[0], plane.o[1], plane.o[2]);
            const gp_Pnt corner = o.Translated(gp_Vec(du) * -D + gp_Vec(dv) * -D);
            const TopoDS_Shape above = BRepPrimAPI_MakeBox(gp_Ax2(corner, dn, du), 2 * D, 2 * D, D).Shape();
            BRepAlgoAPI_Common a(solid, above);
            BRepAlgoAPI_Cut b(solid, above);
            if (!a.IsDone() || !b.IsDone()) return "The body couldn't be split.";
            const auto partsA = solidsOf(a.Shape()), partsB = solidsOf(b.Shape());
            if (partsA.empty() || partsB.empty()) return "The plane doesn't go through that body.";
            std::vector<TopoDS_Shape> result;
            for (std::size_t i = 0; i < solids.size(); ++i) if (int(i) != pick) result.push_back(solids[i]);
            result.insert(result.end(), partsA.begin(), partsA.end());
            result.insert(result.end(), partsB.begin(), partsB.end());
            shape = assemble(result);
            return {};
        });
    }, commit, out);
}

}  // namespace scad
