#include "scad/core.h"

#include <algorithm>
#include <cmath>

#include <BRepLib_ToolTriangulatedShape.hxx>
#include <BRepMesh_IncrementalMesh.hxx>
#include <BRep_Tool.hxx>
#include <Poly_Triangulation.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Face.hxx>
#include <gp_Dir.hxx>
#include <gp_Pnt.hxx>
#include <gp_Trsf.hxx>

#include "test_part.h"

namespace scad {
namespace {

// Unit quaternion whose rotation takes +Z to the normal n.
// Same convention and bias as Filament's SurfaceOrientation.
void normalToQuaternion(const gp_Dir& n, float out[4]) {
    // Tangent frame: t, b = n x t, n (right-handed, no reflection).
    const gp_Dir up = std::abs(n.Z()) < 0.999 ? gp_Dir(0, 0, 1) : gp_Dir(1, 0, 0);
    const gp_Dir t = up.Crossed(n);
    const gp_Dir b = n.Crossed(t);

    // Rotation matrix with columns t, b, n.
    const double m00 = t.X(), m01 = b.X(), m02 = n.X();
    const double m10 = t.Y(), m11 = b.Y(), m12 = n.Y();
    const double m20 = t.Z(), m21 = b.Z(), m22 = n.Z();

    double x, y, z, w;
    const double trace = m00 + m11 + m22;
    if (trace > 0) {
        const double s = std::sqrt(trace + 1.0) * 2.0;
        w = 0.25 * s;
        x = (m21 - m12) / s;
        y = (m02 - m20) / s;
        z = (m10 - m01) / s;
    } else if (m00 > m11 && m00 > m22) {
        const double s = std::sqrt(1.0 + m00 - m11 - m22) * 2.0;
        w = (m21 - m12) / s;
        x = 0.25 * s;
        y = (m01 + m10) / s;
        z = (m02 + m20) / s;
    } else if (m11 > m22) {
        const double s = std::sqrt(1.0 + m11 - m00 - m22) * 2.0;
        w = (m02 - m20) / s;
        x = (m01 + m10) / s;
        y = 0.25 * s;
        z = (m12 + m21) / s;
    } else {
        const double s = std::sqrt(1.0 + m22 - m00 - m11) * 2.0;
        w = (m10 - m01) / s;
        x = (m02 + m20) / s;
        y = (m12 + m21) / s;
        z = 0.25 * s;
    }

    // Filament reads the sign of w as handedness: keep it positive and
    // never exactly zero.
    if (w < 0) { x = -x; y = -y; z = -z; w = -w; }
    constexpr double bias = 1.0 / 32767.0;
    if (w < bias) {
        const double f = std::sqrt(1.0 - bias * bias);
        x *= f; y *= f; z *= f; w = bias;
    }
    out[0] = float(x); out[1] = float(y); out[2] = float(z); out[3] = float(w);
}

}  // namespace

Mesh tessellateTestPart(double chordToleranceMm) {
    const TopoDS_Shape part = detail::makeTestPart();
    BRepMesh_IncrementalMesh(part, chordToleranceMm, Standard_False, 0.3, Standard_True);

    Mesh mesh;
    for (int i = 0; i < 3; ++i) { mesh.min[i] = 1e30f; mesh.max[i] = -1e30f; }

    for (TopExp_Explorer it(part, TopAbs_FACE); it.More(); it.Next()) {
        const TopoDS_Face face = TopoDS::Face(it.Current());
        TopLoc_Location loc;
        Handle(Poly_Triangulation) tri = BRep_Tool::Triangulation(face, loc);
        if (tri.IsNull()) continue;
        if (!tri->HasNormals()) {
            BRepLib_ToolTriangulatedShape::ComputeNormals(face, tri);
        }

        const gp_Trsf trsf = loc.Transformation();
        const bool reversed = face.Orientation() == TopAbs_REVERSED;
        const auto base = std::uint32_t(mesh.vertices.size() / Mesh::kFloatsPerVertex);

        // Each face gets its own vertices, so edges stay sharp.
        for (int n = 1; n <= tri->NbNodes(); ++n) {
            const gp_Pnt p = tri->Node(n).Transformed(trsf);
            gp_Dir normal = tri->Normal(n).Transformed(trsf);
            if (reversed) normal.Reverse();

            float q[4];
            normalToQuaternion(normal, q);
            const float xyz[3] = {float(p.X()), float(p.Y()), float(p.Z())};
            for (int k = 0; k < 3; ++k) {
                mesh.min[k] = std::min(mesh.min[k], xyz[k]);
                mesh.max[k] = std::max(mesh.max[k], xyz[k]);
            }
            mesh.vertices.insert(mesh.vertices.end(), {xyz[0], xyz[1], xyz[2], q[0], q[1], q[2], q[3]});
        }

        // Counter-clockwise winding seen from outside the solid.
        for (int t = 1; t <= tri->NbTriangles(); ++t) {
            int a, b, c;
            tri->Triangle(t).Get(a, b, c);
            if (reversed) std::swap(b, c);
            mesh.indices.insert(mesh.indices.end(),
                                {base + std::uint32_t(a - 1), base + std::uint32_t(b - 1), base + std::uint32_t(c - 1)});
        }
    }
    return mesh;
}

}  // namespace scad
