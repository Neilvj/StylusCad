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

std::string designPrintSupports(const SupportSettings& s, Model& supports) {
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

        std::vector<TopoDS_Shape> fins;
        for (const Overhang& o : faces) {
            double x0, y0, z0, x1, y1, z1;
            o.box.Get(x0, y0, z0, x1, y1, z1);
            if (z1 <= s.gap + 0.1) continue;
            const bool alongX = (x1 - x0) >= (y1 - y0);  // walls run along the longer side
            // Walls kept just inside the overhang's edges.
            const double inset = s.thickness / 2 + 0.2;
            double across0 = (alongX ? y0 : x0) + inset, across1 = (alongX ? y1 : x1) - inset;
            if (across1 < across0) across0 = across1 = ((alongX ? y0 : x0) + (alongX ? y1 : x1)) / 2;
            const double len0 = (alongX ? x0 : y0) - 1, len1 = (alongX ? x1 : y1) + 1;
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

            std::vector<TopoDS_Shape> slabs, teeth, pads;
            for (int w = 0; w < walls; ++w) {
                const double c = first + step * w;
                auto box = [&](double a0, double a1, double l0, double l1, double zlo, double zhi) {
                    return alongX ? BRepPrimAPI_MakeBox(gp_Pnt(l0, a0, zlo), gp_Pnt(l1, a1, zhi)).Shape()
                                  : BRepPrimAPI_MakeBox(gp_Pnt(a0, l0, zlo), gp_Pnt(a1, l1, zhi)).Shape();
                };
                slabs.push_back(box(c - s.thickness / 2, c + s.thickness / 2, len0, len1, -1, z1 + 1));
                if (s.gap > 0) {
                    for (double t = len0 + 1 + s.toothSpacing / 2; t < len1 - 1; t += s.toothSpacing) {
                        teeth.push_back(box(c - s.thickness / 2, c + s.thickness / 2, t - s.toothWidth / 2, t + s.toothWidth / 2, -1, z1 + 1));
                    }
                }
                if (s.padHeight > 0) pads.push_back(box(c - s.padWidth / 2, c + s.padWidth / 2, len0 + 1, len1 - 1, 0, s.padHeight));
            }
            BRepAlgoAPI_Common walls3(space.Shape(), compound(slabs));
            if (!walls3.IsDone()) continue;
            TopoDS_Shape fin = walls3.Shape();
            if (s.gap > 0 && !teeth.empty()) {
                BRepAlgoAPI_Common t3(layer.Shape(), compound(teeth));
                if (t3.IsDone()) { BRepAlgoAPI_Fuse f(fin, t3.Shape()); if (f.IsDone()) fin = f.Shape(); }
            }
            if (!pads.empty()) {
                BRepAlgoAPI_Fuse f(fin, compound(pads));
                if (f.IsDone()) fin = f.Shape();
            }
            // Keep clear of the rest of the part (other walls below the overhang).
            BRepAlgoAPI_Cut clear(fin, partAll);
            if (clear.IsDone()) fin = clear.Shape();
            for (TopExp_Explorer it(fin, TopAbs_SOLID); it.More(); it.Next()) fins.push_back(it.Current());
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

void designPrintClearSupports() { detail::designSetPrintSupports(TopoDS_Shape()); }

}  // namespace scad
