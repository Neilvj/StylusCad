#include <algorithm>
#include <cctype>
#include <exception>
#include <string>

#include <IFSelect_ReturnStatus.hxx>
#include <Poly_Triangulation.hxx>
#include <RWStl.hxx>
#include <STEPControl_Reader.hxx>
#include <Standard_Failure.hxx>
#include <TopoDS_Shape.hxx>
#include <gp_Vec.hxx>

#include "scad/core.h"
#include "design_state.h"
#include "tessellate.h"

namespace scad {
namespace {

std::string lowerExtension(const std::string& path) {
    const auto dot = path.find_last_of('.');
    if (dot == std::string::npos) return {};
    std::string ext = path.substr(dot + 1);
    std::transform(ext.begin(), ext.end(), ext.begin(), [](unsigned char c) { return char(std::tolower(c)); });
    return ext;
}

// Reads a STEP file's shape (mm). Returns "" or an error.
std::string readStep(const std::string& path, TopoDS_Shape& shape) {
    STEPControl_Reader reader;
    if (reader.ReadFile(path.c_str()) != IFSelect_RetDone) {
        return "Couldn't read this STEP file.";
    }
    reader.TransferRoots();
    shape = reader.OneShape();
    if (shape.IsNull()) {
        return "The STEP file has no solids or surfaces in it.";
    }
    return {};
}

std::string loadStep(const std::string& path, Model& out) {
    TopoDS_Shape shape;
    if (std::string error = readStep(path, shape); !error.empty()) return error;
    detail::tessellateShape(shape, detail::defaultChordTolerance(shape), out);
    if (out.mesh.indices.empty()) {
        return "The STEP file has no surfaces that can be shown.";
    }
    detail::designSetShape(shape, out);  // a real solid: extrude and cut work on it
    return {};
}

// STL is already triangles: each one is shown flat, with its own normal.
std::string loadStl(const std::string& path, Model& out) {
    const Handle(Poly_Triangulation) tri = RWStl::ReadFile(path.c_str());
    if (tri.IsNull() || tri->NbTriangles() == 0) {
        return "Couldn't read this STL file.";
    }
    if (tri->NbTriangles() > 3'000'000) {
        return "This STL has more than 3 million triangles, which is too many for now.";
    }

    Mesh& mesh = out.mesh;
    mesh = Mesh{};
    out.edges.clear();
    for (int i = 0; i < 3; ++i) { mesh.min[i] = 1e30f; mesh.max[i] = -1e30f; }
    mesh.vertices.reserve(std::size_t(tri->NbTriangles()) * 3 * Mesh::kFloatsPerVertex);

    for (int t = 1; t <= tri->NbTriangles(); ++t) {
        int a, b, c;
        tri->Triangle(t).Get(a, b, c);
        const gp_Pnt p[3] = {tri->Node(a), tri->Node(b), tri->Node(c)};
        const gp_Vec n = gp_Vec(p[0], p[1]).Crossed(gp_Vec(p[0], p[2]));
        if (n.Magnitude() < 1e-12) continue;  // zero-area triangle

        float q[4];
        detail::normalToQuaternion(gp_Dir(n), q);
        const auto base = std::uint32_t(mesh.vertices.size() / Mesh::kFloatsPerVertex);
        for (const gp_Pnt& v : p) {
            const float xyz[3] = {float(v.X()), float(v.Y()), float(v.Z())};
            for (int k = 0; k < 3; ++k) {
                mesh.min[k] = std::min(mesh.min[k], xyz[k]);
                mesh.max[k] = std::max(mesh.max[k], xyz[k]);
            }
            mesh.vertices.insert(mesh.vertices.end(), {xyz[0], xyz[1], xyz[2], q[0], q[1], q[2], q[3]});
        }
        mesh.indices.insert(mesh.indices.end(), {base, base + 1, base + 2});
    }
    if (mesh.indices.empty()) return "The STL file has no usable triangles.";
    detail::designSetMesh(out);  // shown, but no solid operations
    return {};
}

}  // namespace

std::string designInsertStepComponent(const std::string& path, const std::string& name, Model& out) {
    try {
        TopoDS_Shape shape;
        if (std::string error = readStep(path, shape); !error.empty()) return error;
        return detail::designAddShapeComponent(name, shape, out);
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    }
}

std::string loadModelFile(const std::string& path, Model& out) {
    try {
        const std::string ext = lowerExtension(path);
        if (ext == "step" || ext == "stp") return loadStep(path, out);
        if (ext == "stl") return loadStl(path, out);
        return "Only STEP (.step, .stp) and STL (.stl) files can be opened.";
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    } catch (const std::bad_alloc&) {
        return "Not enough memory to open this file.";
    } catch (const std::exception& e) {
        return std::string("Error: ") + e.what();
    }
}

}  // namespace scad
