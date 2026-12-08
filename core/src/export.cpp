#include <cmath>
#include <cstdio>
#include <fstream>
#include <map>
#include <mutex>
#include <tuple>

#include <BRepMesh_IncrementalMesh.hxx>
#include <BRep_Tool.hxx>
#include <Interface_Static.hxx>
#include <Poly_Triangulation.hxx>
#include <STEPControl_Writer.hxx>
#include <Standard_Failure.hxx>
#include <StlAPI_Writer.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Face.hxx>

#include "design_state.h"
#include "scad/core.h"
#include "tessellate.h"

namespace scad {
namespace {

// Export meshes are three times finer than the screen mesh: smooth prints.
double exportTolerance(const TopoDS_Shape& shape) {
    return std::max(0.005, detail::defaultChordTolerance(shape) / 3);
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

}  // namespace

std::string designExportStep(const std::string& path) {
    return guarded([&]() -> std::string {
        const TopoDS_Shape shape = detail::designShape();
        if (shape.IsNull()) return "There's no solid to export yet.";
        STEPControl_Writer writer;
        Interface_Static::SetCVal("write.step.unit", "MM");
        if (writer.Transfer(shape, STEPControl_AsIs) != IFSelect_RetDone) return "The design couldn't be converted to STEP.";
        if (writer.Write(path.c_str()) != IFSelect_RetDone) return "The STEP file couldn't be written.";
        return {};
    });
}

std::string designExportStl(const std::string& path) {
    return guarded([&]() -> std::string {
        const TopoDS_Shape shape = detail::designShape();
        if (shape.IsNull()) return "There's no solid to export yet.";
        BRepMesh_IncrementalMesh(shape, exportTolerance(shape), Standard_False, 0.2, Standard_True);
        StlAPI_Writer writer;
        writer.ASCIIMode() = Standard_False;
        if (!writer.Write(shape, path.c_str())) return "The STL file couldn't be written.";
        return {};
    });
}

namespace {

// One welded triangle mesh per body (solid), so slicers see closed surfaces.
struct Welded {
    std::vector<double> xyz;
    std::vector<std::uint32_t> tris;
};

std::vector<Welded> weldedBodies(const TopoDS_Shape& shape) {
    BRepMesh_IncrementalMesh(shape, exportTolerance(shape), Standard_False, 0.2, Standard_True);
    std::vector<TopoDS_Shape> bodies;
    for (TopExp_Explorer it(shape, TopAbs_SOLID); it.More(); it.Next()) bodies.push_back(it.Current());
    if (bodies.empty()) bodies.push_back(shape);  // surfaces only: one mesh

    std::vector<Welded> out;
    for (const TopoDS_Shape& body : bodies) {
        Welded w;
        std::map<std::tuple<long long, long long, long long>, std::uint32_t> weld;
        auto vertex = [&](const gp_Pnt& p) {
            const auto key = std::make_tuple(std::llround(p.X() * 1e4), std::llround(p.Y() * 1e4), std::llround(p.Z() * 1e4));
            auto found = weld.find(key);
            if (found != weld.end()) return found->second;
            const auto index = std::uint32_t(w.xyz.size() / 3);
            w.xyz.insert(w.xyz.end(), {p.X(), p.Y(), p.Z()});
            weld.emplace(key, index);
            return index;
        };
        for (TopExp_Explorer it(body, TopAbs_FACE); it.More(); it.Next()) {
            const TopoDS_Face face = TopoDS::Face(it.Current());
            TopLoc_Location loc;
            const Handle(Poly_Triangulation) tri = BRep_Tool::Triangulation(face, loc);
            if (tri.IsNull()) continue;
            const gp_Trsf trsf = loc.Transformation();
            const bool reversed = face.Orientation() == TopAbs_REVERSED;
            for (int t = 1; t <= tri->NbTriangles(); ++t) {
                int a, b, c;
                tri->Triangle(t).Get(a, b, c);
                if (reversed) std::swap(b, c);
                const std::uint32_t i = vertex(tri->Node(a).Transformed(trsf));
                const std::uint32_t j = vertex(tri->Node(b).Transformed(trsf));
                const std::uint32_t k = vertex(tri->Node(c).Transformed(trsf));
                if (i != j && j != k && i != k) w.tris.insert(w.tris.end(), {i, j, k});
            }
        }
        if (!w.tris.empty()) out.push_back(std::move(w));
    }
    return out;
}

}  // namespace

std::string designExport3mfModel(const std::string& path) {
    return guarded([&]() -> std::string {
        const TopoDS_Shape shape = detail::designShape();
        if (shape.IsNull()) return "There's no solid to export yet.";
        const std::vector<Welded> bodies = weldedBodies(shape);
        if (bodies.empty()) return "The design has no surfaces to export.";

        std::ofstream out(path, std::ios::binary);
        if (!out) return "The 3MF file couldn't be written.";
        out << "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
               "<model unit=\"millimeter\" xml:lang=\"en-US\" "
               "xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">\n"
               " <metadata name=\"Application\">Stylus CAD</metadata>\n <resources>\n";
        char line[160];
        for (std::size_t b = 0; b < bodies.size(); ++b) {
            out << "  <object id=\"" << (b + 1) << "\" name=\"Body " << (b + 1) << "\" type=\"model\">\n"
                << "   <mesh>\n    <vertices>\n";
            const Welded& w = bodies[b];
            for (std::size_t v = 0; v < w.xyz.size(); v += 3) {
                std::snprintf(line, sizeof line, "     <vertex x=\"%.5f\" y=\"%.5f\" z=\"%.5f\"/>\n", w.xyz[v], w.xyz[v + 1], w.xyz[v + 2]);
                out << line;
            }
            out << "    </vertices>\n    <triangles>\n";
            for (std::size_t t = 0; t < w.tris.size(); t += 3) {
                std::snprintf(line, sizeof line, "     <triangle v1=\"%u\" v2=\"%u\" v3=\"%u\"/>\n", w.tris[t], w.tris[t + 1], w.tris[t + 2]);
                out << line;
            }
            out << "    </triangles>\n   </mesh>\n  </object>\n";
        }
        out << " </resources>\n <build>\n";
        for (std::size_t b = 0; b < bodies.size(); ++b) out << "  <item objectid=\"" << (b + 1) << "\"/>\n";
        out << " </build>\n</model>\n";
        return out.good() ? std::string() : std::string("The 3MF file couldn't be written.");
    });
}

std::string designExportObj(const std::string& path) {
    return guarded([&]() -> std::string {
        const TopoDS_Shape shape = detail::designShape();
        if (shape.IsNull()) return "There's no solid to export yet.";
        const std::vector<Welded> bodies = weldedBodies(shape);
        if (bodies.empty()) return "The design has no surfaces to export.";

        std::ofstream out(path, std::ios::binary);
        if (!out) return "The OBJ file couldn't be written.";
        out << "# Stylus CAD export, units: millimetres\n";
        char line[160];
        std::size_t base = 1;  // OBJ vertex numbers start at 1 and run on across objects
        for (std::size_t b = 0; b < bodies.size(); ++b) {
            const Welded& w = bodies[b];
            out << "o Body_" << (b + 1) << "\n";
            for (std::size_t v = 0; v < w.xyz.size(); v += 3) {
                std::snprintf(line, sizeof line, "v %.5f %.5f %.5f\n", w.xyz[v], w.xyz[v + 1], w.xyz[v + 2]);
                out << line;
            }
            for (std::size_t t = 0; t < w.tris.size(); t += 3) {
                std::snprintf(line, sizeof line, "f %zu %zu %zu\n", base + w.tris[t], base + w.tris[t + 1], base + w.tris[t + 2]);
                out << line;
            }
            base += w.xyz.size() / 3;
        }
        return out.good() ? std::string() : std::string("The OBJ file couldn't be written.");
    });
}

int designBodyCount() {
    const TopoDS_Shape shape = detail::designShape();
    if (shape.IsNull()) return 0;
    int n = 0;
    for (TopExp_Explorer it(shape, TopAbs_SOLID); it.More(); it.Next()) ++n;
    return n;
}

}  // namespace scad
