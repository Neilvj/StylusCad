// Print view: turning the design to its print orientation, finding the
// overhangs that need support, and building breakaway support fins.
//
// The fins follow the "designed-in support" idea (see also the MIT-licensed
// Support Fins project, github.com/gittrahan/support-fins): thin walls from
// the bed up to just under each overhang, touching it only through small
// teeth so they snap off. Our implementation is our own, on B-Rep geometry.
#include <algorithm>
#include <array>
#include <cmath>
#include <string>
#include <vector>

#include <BRepAdaptor_Surface.hxx>
#include <BRepAlgoAPI_Common.hxx>
#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_MakePolygon.hxx>
#include <BRepAlgoAPI_Cut.hxx>
#include <BRepAlgoAPI_Fuse.hxx>
#include <BRepBndLib.hxx>
#include <BRepBuilderAPI_MakeVertex.hxx>
#include <BRepBuilderAPI_Transform.hxx>
#include <BRepExtrema_DistShapeShape.hxx>
#include <BRepGProp.hxx>
#include <BRepPrimAPI_MakeBox.hxx>
#include <BRepPrimAPI_MakePrism.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <Bnd_Box.hxx>
#include <GProp_GProps.hxx>
#include <Poly_Triangulation.hxx>
#include <gp_Quaternion.hxx>
#include <Standard_Failure.hxx>
#include <TopExp_Explorer.hxx>
#include <TopLoc_Location.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Face.hxx>

#include "design_state.h"
#include "scad/core.h"
#include "tessellate.h"

namespace scad {
namespace {

gp_Trsf gOrient;          // current print orientation (rotation + lift onto the bed)
double gThreshold = 45;   // overhang angle limit, degrees from vertical

TopoDS_Shape compound(const std::vector<TopoDS_Shape>& shapes) {
    BRep_Builder b;
    TopoDS_Compound c;
    b.MakeCompound(c);
    for (const auto& s : shapes) if (!s.IsNull()) b.Add(c, s);
    return c;
}

// The visible design, turned for printing.
std::vector<TopoDS_Shape> turned() {
    std::vector<TopoDS_Shape> out;
    for (const auto& s : detail::designUnturnedShapes()) out.push_back(s.Moved(TopLoc_Location(gOrient)));
    return out;
}

struct Overhang {
    TopoDS_Face face;
    double area = 0;
    Bnd_Box box;
};

// Faces (print coordinates) that point down more than the limit allows and
// don't sit on the bed. Also fills a mesh of their triangles for display.
std::vector<Overhang> findOverhangs(const std::vector<TopoDS_Shape>& shapes, Model* mesh) {
    std::vector<Overhang> out;
    const double limit = -std::sin(gThreshold * M_PI / 180.0);
    for (const auto& shape : shapes) {
        // Make sure every face has triangles.
        Model scratch;
        detail::tessellateShape(shape, detail::defaultChordTolerance(shape), scratch);
        for (TopExp_Explorer it(shape, TopAbs_FACE); it.More(); it.Next()) {
            const TopoDS_Face face = TopoDS::Face(it.Current());
            TopLoc_Location loc;
            const Handle(Poly_Triangulation) tri = BRep_Tool::Triangulation(face, loc);
            if (tri.IsNull()) continue;
            const gp_Trsf t = loc.Transformation();
            const bool reversed = face.Orientation() == TopAbs_REVERSED;
            double down = 0, total = 0, zmin = 1e300;
            std::vector<std::array<gp_Pnt, 3>> tris;
            for (int i = 1; i <= tri->NbTriangles(); ++i) {
                int a, b, c;
                tri->Triangle(i).Get(a, b, c);
                if (reversed) std::swap(b, c);
                const gp_Pnt p0 = tri->Node(a).Transformed(t), p1 = tri->Node(b).Transformed(t), p2 = tri->Node(c).Transformed(t);
                gp_Vec n = gp_Vec(p0, p1).Crossed(gp_Vec(p0, p2));
                const double area = n.Magnitude() / 2;
                if (area < 1e-12) continue;
                n.Normalize();
                total += area;
                zmin = std::min({zmin, p0.Z(), p1.Z(), p2.Z()});
                if (n.Z() < limit) { down += area; tris.push_back({p0, p1, p2}); }
            }
            if (total <= 0 || down < total * 0.5 || zmin < 0.2) continue;  // mostly not overhanging, or on the bed
            Overhang o;
            o.face = face;
            o.area = down;
            BRepBndLib::Add(face, o.box);
            out.push_back(o);
            if (mesh) {
                for (const auto& tr : tris) {
                    const auto base = std::uint32_t(mesh->mesh.vertices.size() / Mesh::kFloatsPerVertex);
                    for (const gp_Pnt& p : tr) {
                        // Lifted a hair so the red sits on top of the part.
                        mesh->mesh.vertices.insert(mesh->mesh.vertices.end(),
                            {float(p.X()), float(p.Y()), float(p.Z() - 0.02), 0.f, 0.f, 0.f, 1.f});
                    }
                    mesh->mesh.indices.insert(mesh->mesh.indices.end(), {base, base + 1, base + 2});
                }
            }
        }
    }
    return out;
}

}  // namespace

void designPrintView(bool on, const double rot[9], double thresholdDeg, Model& out, Model& overhangs, PrintInfo& info) {
    std::lock_guard lock(detail::designMutex());
    info = PrintInfo();
    if (!on) {
        detail::designSetPrint(false, gp_Trsf());
        designCurrent(out);
        return;
    }
    try {
        gThreshold = std::clamp(thresholdDeg, 5.0, 85.0);
        gp_Trsf r;
        r.SetValues(rot[0], rot[1], rot[2], 0, rot[3], rot[4], rot[5], 0, rot[6], rot[7], rot[8], 0);
        // Turn, then sit it on the bed (z = 0), centred on the origin.
        Bnd_Box box;
        for (const auto& s : detail::designUnturnedShapes()) BRepBndLib::Add(s.Moved(TopLoc_Location(r)), box);
        gp_Trsf lift;
        if (!box.IsVoid()) {
            double x0, y0, z0, x1, y1, z1;
            box.Get(x0, y0, z0, x1, y1, z1);
            lift.SetTranslation(gp_Vec(-(x0 + x1) / 2, -(y0 + y1) / 2, -z0));
            info.size[0] = x1 - x0; info.size[1] = y1 - y0; info.size[2] = z1 - z0;
            info.height = z1 - z0;
        }
        const gp_Trsf next = lift * r;
        bool changed = false;
        for (int i = 1; i <= 3; ++i)
            for (int j = 1; j <= 4; ++j) if (std::abs(gOrient.Value(i, j) - next.Value(i, j)) > 1e-9) changed = true;
        gOrient = lift * r;
        detail::designSetPrint(true, gOrient);
        if (changed) detail::designSetPrintSupports(TopoDS_Shape());  // old fins no longer fit
        const auto faces = findOverhangs(turned(), &overhangs);
        info.overhangFaces = int(faces.size());
        for (const auto& f : faces) info.overhangArea += f.area;
        designCurrent(out);
    } catch (const Standard_Failure&) {
        designCurrent(out);
    }
}

bool designPrintSuggest(double thresholdDeg, double rot[9], double& overhangArea) {
    std::lock_guard lock(detail::designMutex());
    try {
        // Every triangle of the design (design coordinates), with its area and normal.
        struct Tri { gp_Pnt p[3]; gp_Vec n; double area; };
        std::vector<Tri> tris;
        struct Flat { gp_Vec n; double area; };
        std::vector<Flat> flats;
        double total = 0;
        for (const auto& shape : detail::designUnturnedShapes()) {
            Model scratch;
            detail::tessellateShape(shape, detail::defaultChordTolerance(shape), scratch);
            for (TopExp_Explorer it(shape, TopAbs_FACE); it.More(); it.Next()) {
                const TopoDS_Face face = TopoDS::Face(it.Current());
                TopLoc_Location loc;
                const Handle(Poly_Triangulation) tri = BRep_Tool::Triangulation(face, loc);
                if (tri.IsNull()) continue;
                const gp_Trsf t = loc.Transformation();
                const bool reversed = face.Orientation() == TopAbs_REVERSED;
                gp_Vec faceN(0, 0, 0);
                double faceArea = 0;
                for (int i = 1; i <= tri->NbTriangles(); ++i) {
                    int a, b, c;
                    tri->Triangle(i).Get(a, b, c);
                    if (reversed) std::swap(b, c);
                    Tri tr{{tri->Node(a).Transformed(t), tri->Node(b).Transformed(t), tri->Node(c).Transformed(t)}, {}, 0};
                    gp_Vec n = gp_Vec(tr.p[0], tr.p[1]).Crossed(gp_Vec(tr.p[0], tr.p[2]));
                    tr.area = n.Magnitude() / 2;
                    if (tr.area < 1e-12) continue;
                    faceN += n;
                    faceArea += tr.area;
                    tr.n = n.Normalized();
                    tris.push_back(tr);
                }
                total += faceArea;
                if (BRepAdaptor_Surface(face).GetType() == GeomAbs_Plane && faceN.Magnitude() > 1e-12)
                    flats.push_back({faceN.Normalized(), faceArea});
            }
        }
        if (tris.empty()) return false;
        // Candidate "down" directions: the six axes, and the biggest flat faces.
        std::vector<gp_Vec> downs = {{0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        std::sort(flats.begin(), flats.end(), [](const Flat& a, const Flat& b) { return a.area > b.area; });
        for (std::size_t k = 0; k < flats.size() && k < 8; ++k) if (flats[k].area > total * 0.02) downs.push_back(flats[k].n);

        const double limit = -std::sin(std::clamp(thresholdDeg, 5.0, 85.0) * M_PI / 180.0);
        double bestScore = 1e300;
        gp_Trsf best;
        double bestOver = 0;
        for (const gp_Vec& d : downs) {
            // Turn so d points straight down.
            gp_Trsf r;
            const gp_Vec target(0, 0, -1);
            if (d.IsOpposite(target, 1e-9)) r.SetRotation(gp_Ax1(gp_Pnt(0, 0, 0), gp_Dir(1, 0, 0)), M_PI);
            else if (!d.IsParallel(target, 1e-9)) r.SetRotation(gp_Quaternion(d, target));
            double zmin = 1e300, zmax = -1e300;
            for (const auto& tr : tris) for (const auto& p : tr.p) { const double z = p.Transformed(r).Z(); zmin = std::min(zmin, z); zmax = std::max(zmax, z); }
            double over = 0, contact = 0;
            for (const auto& tr : tris) {
                const double nz = tr.n.Transformed(r).Z();
                double lo = 1e300, hi = -1e300;
                for (const auto& p : tr.p) { const double z = p.Transformed(r).Z(); lo = std::min(lo, z); hi = std::max(hi, z); }
                if (nz < -0.98 && hi < zmin + 0.2) contact += tr.area;
                else if (nz < limit && lo > zmin + 0.2) over += tr.area;
            }
            // Overhang matters most; bed contact helps it stick; lower is faster and steadier.
            const double score = over - 0.25 * contact + 0.002 * std::sqrt(total) * (zmax - zmin);
            if (score < bestScore - 1e-6) { bestScore = score; best = r; bestOver = over; }
        }
        for (int i = 0; i < 3; ++i) for (int j = 0; j < 3; ++j) rot[3 * i + j] = best.Value(i + 1, j + 1);
        overhangArea = bestOver;
        return true;
    } catch (const Standard_Failure&) {
        return false;
    }
}

std::string designPrintSupports(const SupportSettings& s, Model& supports) {
    std::lock_guard lock(detail::designMutex());
    try {
        if (s.thickness <= 0 || s.spacing <= 0 || s.gap < 0) return "Check the fin values.";
        const std::vector<TopoDS_Shape> parts = turned();
        if (parts.empty()) return "There's nothing to support.";
        const TopoDS_Shape partAll = compound(parts);
        std::vector<Overhang> faces = findOverhangs(parts, nullptr);
        // Only the tapped overhangs, when some were tapped.
        if (!s.only.empty()) {
            std::vector<Overhang> chosen;
            for (std::size_t i = 0; i + 2 < s.only.size(); i += 3) {
                const TopoDS_Shape probe = BRepBuilderAPI_MakeVertex(gp_Pnt(s.only[i], s.only[i + 1], s.only[i + 2])).Vertex();
                int best = -1;
                double bestDist = 1.0;  // mm
                for (std::size_t k = 0; k < faces.size(); ++k) {
                    BRepExtrema_DistShapeShape d(probe, faces[k].face);
                    if (d.IsDone() && d.Value() < bestDist) { bestDist = d.Value(); best = int(k); }
                }
                if (best >= 0) chosen.push_back(faces[std::size_t(best)]);
            }
            faces = chosen;
        }
        faces.erase(std::remove_if(faces.begin(), faces.end(), [&](const Overhang& o) { return o.area < s.minArea; }), faces.end());
        if (faces.empty()) return s.only.empty() ? "Nothing here needs support at this angle." : "Tap red (overhanging) areas.";

        // The part grown by the gap sideways: fins keep that clear of side walls,
        // so they never fuse to the part (only the teeth touch it).
        std::vector<TopoDS_Shape> grown{partAll};
        for (int k = 0; k < 4; ++k) {
            gp_Trsf t;
            t.SetTranslation(gp_Vec(k == 0 ? s.gap : k == 1 ? -s.gap : 0, k == 2 ? s.gap : k == 3 ? -s.gap : 0, 0));
            if (s.gap > 0) grown.push_back(partAll.Moved(TopLoc_Location(t)));
        }
        const TopoDS_Shape clearance = compound(grown);
        const double toothThick = s.toothThickness > 0 ? std::min(s.toothThickness, s.thickness) : s.thickness;
        const double slope = 1.0 / std::tan(std::clamp(s.triangleAngle, 20.0, 70.0) * M_PI / 180.0);  // drop per mm

        auto distToPart = [&](double x, double y, double z) {
            BRepExtrema_DistShapeShape d(BRepBuilderAPI_MakeVertex(gp_Pnt(x, y, z)).Vertex(), partAll);
            return d.IsDone() ? d.Value() : 1e300;
        };

        std::vector<TopoDS_Shape> fins;
        for (const Overhang& o : faces) {
            double x0, y0, z0, x1, y1, z1;
            o.box.Get(x0, y0, z0, x1, y1, z1);
            if (z1 <= s.gap + 0.1) continue;
            bool alongX = (x1 - x0) >= (y1 - y0);  // walls run along the longer side
            if (s.shape == 1) {
                // Triangles hang from a side wall: run the walls out from it.
                const double zp = std::max(0.5, z1 - std::min(5.0, z1 / 2));
                const double cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
                auto oneEnd = [&](bool ax) {
                    const bool a0 = ax ? distToPart(x0 + 0.6, cy, zp) < 2.0 : distToPart(cx, y0 + 0.6, zp) < 2.0;
                    const bool a1 = ax ? distToPart(x1 - 0.6, cy, zp) < 2.0 : distToPart(cx, y1 - 0.6, zp) < 2.0;
                    return a0 != a1;
                };
                const bool ex = oneEnd(true), ey = oneEnd(false);
                if (ex != ey) alongX = ex;
            }
            // Walls kept just inside the overhang's edges.
            const double inset = s.thickness / 2 + 0.2;
            double across0 = (alongX ? y0 : x0) + inset, across1 = (alongX ? y1 : x1) - inset;
            if (across1 < across0) across0 = across1 = ((alongX ? y0 : x0) + (alongX ? y1 : x1)) / 2;
            const double f0 = alongX ? x0 : y0, f1 = alongX ? x1 : y1;  // face extent along the walls
            const double len0 = f0 - 1, len1 = f1 + 1;
            const double width = across1 - across0;
            const int walls = std::max(1, int(std::floor(width / s.spacing)) + 1);
            const double step = walls > 1 ? width / (walls - 1) : 0;
            const double first = walls > 1 ? across0 : (across0 + across1) / 2;

            // The space under the face, ending `gap` below it, down to the bed.
            gp_Trsf down;
            down.SetTranslation(gp_Vec(0, 0, -s.gap));
            const TopoDS_Shape lowered = BRepBuilderAPI_Transform(o.face, down, Standard_True).Shape();
            BRepPrimAPI_MakePrism below(lowered, gp_Vec(0, 0, -(z1 + 10)));
            const TopoDS_Shape bed = BRepPrimAPI_MakeBox(gp_Pnt(x0 - 50, y0 - 50, 0), gp_Pnt(x1 + 50, y1 + 50, z1 + 1)).Shape();
            BRepAlgoAPI_Common space(below.Shape(), bed);
            // The thin layer between fin tops and the face, where only teeth go.
            BRepPrimAPI_MakePrism layer(o.face, gp_Vec(0, 0, -s.gap));
            BRepPrimAPI_MakePrism underFace(o.face, gp_Vec(0, 0, -(z1 + 10)));

            // A box in wall coordinates: across a0..a1, along l0..l1, height z.
            auto box = [&](double a0, double a1, double l0, double l1, double zlo, double zhi) {
                return alongX ? BRepPrimAPI_MakeBox(gp_Pnt(l0, a0, zlo), gp_Pnt(l1, a1, zhi)).Shape()
                              : BRepPrimAPI_MakeBox(gp_Pnt(a0, l0, zlo), gp_Pnt(a1, l1, zhi)).Shape();
            };
            auto at = [&](double c, double l, double z) { return alongX ? gp_Pnt(l, c, z) : gp_Pnt(c, l, z); };
            // Tooth positions along the wall: a set number, or every toothSpacing.
            std::vector<double> toothAt;
            if (s.teethPerFin > 0) {
                const int n = int(s.teethPerFin);
                for (int k = 0; k < n; ++k) toothAt.push_back(f0 + (f1 - f0) * (k + 0.5) / n);
            } else {
                for (double t = f0 + s.toothSpacing / 2; t < f1; t += s.toothSpacing) toothAt.push_back(t);
            }

            for (int w = 0; w < walls; ++w) {
                const double c = first + step * w;
                BRepAlgoAPI_Common wall(space.Shape(), box(c - s.thickness / 2, c + s.thickness / 2, len0, len1, -1, z1 + 1));
                if (!wall.IsDone()) continue;
                BRepAlgoAPI_Cut cleared(wall.Shape(), clearance);
                if (!cleared.IsDone()) continue;
                TopoDS_Shape fin = cleared.Shape();
                std::vector<TopoDS_Shape> extra;

                // Triangle: hangs from a side wall instead of standing on the bed, when
                // exactly one end of the fin is next to the part.
                bool hanging = false;
                if (s.shape == 1) {
                    const double zp = std::max(0.5, z1 - std::min(5.0, z1 / 2));
                    const auto probe = [&](double l) { const gp_Pnt p = at(c, l, zp); return distToPart(p.X(), p.Y(), p.Z()) < 2.0; };
                    const bool nearStart = probe(f0 + 0.6), nearEnd = probe(f1 - 0.6);
                    if (nearStart != nearEnd) {
                        const double a = nearStart ? f0 : f1, b = nearStart ? f1 : f0;  // wall end, free end
                        const double sg = b > a ? 1.0 : -1.0;
                        const double bottomAtWall = z1 - (std::abs(b - a) + 1) * slope;
                        if (bottomAtWall > 0.5) {
                            // Keep what's above the sloping line from the free end down to the wall.
                            BRepBuilderAPI_MakePolygon poly;
                            poly.Add(at(c - 5, b + sg, z1 + 5));
                            poly.Add(at(c - 5, b + sg, z1 + slope));
                            poly.Add(at(c - 5, a - sg, bottomAtWall));
                            poly.Add(at(c - 5, a - sg, z1 + 5));
                            poly.Close();
                            const TopoDS_Shape keep = BRepPrimAPI_MakePrism(BRepBuilderAPI_MakeFace(poly.Wire()).Face(),
                                alongX ? gp_Vec(0, 10, 0) : gp_Vec(10, 0, 0)).Shape();
                            BRepAlgoAPI_Common tri(fin, keep);
                            if (tri.IsDone()) { fin = tri.Shape(); hanging = true; }
                            // Teeth up the wall side, bridging the gap to the part.
                            gp_Trsf toward;
                            toward.SetTranslation(alongX ? gp_Vec(sg * s.gap, 0, 0) : gp_Vec(0, sg * s.gap, 0));
                            BRepAlgoAPI_Cut sliver(partAll.Moved(TopLoc_Location(toward)), partAll);
                            if (sliver.IsDone()) {
                                std::vector<TopoDS_Shape> wallTeeth;
                                for (double z = bottomAtWall + s.toothWidth; z < z1 - s.gap - s.toothWidth / 2; z += s.toothSpacing) {
                                    wallTeeth.push_back(box(c - toothThick / 2, c + toothThick / 2, std::min(a, a - sg * 2), std::max(a, a - sg * 2) + 2 * std::abs(sg),
                                                            z - s.toothWidth / 2, z + s.toothWidth / 2));
                                }
                                if (!wallTeeth.empty()) {
                                    BRepAlgoAPI_Common wt(sliver.Shape(), compound(wallTeeth));
                                    if (wt.IsDone()) {
                                        BRepAlgoAPI_Common inside(wt.Shape(), underFace.Shape());
                                        if (inside.IsDone()) extra.push_back(inside.Shape());
                                    }
                                }
                            }
                        }
                    }
                }

                // Teeth along the top, bridging the gap to the overhang.
                if (s.gap > 0 && !toothAt.empty()) {
                    std::vector<TopoDS_Shape> teeth;
                    for (double t : toothAt) teeth.push_back(box(c - toothThick / 2, c + toothThick / 2, t - s.toothWidth / 2, t + s.toothWidth / 2, -1, z1 + 1));
                    BRepAlgoAPI_Common top(layer.Shape(), compound(teeth));
                    if (top.IsDone()) {
                        BRepAlgoAPI_Cut free(top.Shape(), partAll);
                        extra.push_back(free.IsDone() ? free.Shape() : top.Shape());
                    }
                }
                // Feet on the bed, for fins that stand on it.
                if (s.padHeight > 0 && !hanging) {
                    BRepAlgoAPI_Cut foot(box(c - s.padWidth / 2, c + s.padWidth / 2, f0, f1, 0, s.padHeight), clearance);
                    if (foot.IsDone()) extra.push_back(foot.Shape());
                }
                for (const auto& e : extra) {
                    BRepAlgoAPI_Fuse f(fin, e);
                    if (f.IsDone()) fin = f.Shape();
                }
                for (TopExp_Explorer it(fin, TopAbs_SOLID); it.More(); it.Next()) fins.push_back(it.Current());
            }
        }
        if (fins.empty()) return "No fins fit under those overhangs.";
        const TopoDS_Shape all = compound(fins);
        detail::designSetPrintSupports(all);
        Model m;
        detail::tessellateShape(all, detail::defaultChordTolerance(all), m);
        supports = m;
        return {};
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    }
}

void designPrintClearSupports() {
    std::lock_guard lock(detail::designMutex());
    detail::designSetPrintSupports(TopoDS_Shape());
}

}  // namespace scad
