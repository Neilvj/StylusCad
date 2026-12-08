#include "scad/core.h"

#include <cmath>
#include <numbers>
#include <sstream>

#include <BRepAlgoAPI_Cut.hxx>
#include <BRepGProp.hxx>
#include <BRepMesh_IncrementalMesh.hxx>
#include <BRepPrimAPI_MakeBox.hxx>
#include <BRepPrimAPI_MakeCylinder.hxx>
#include <BRep_Tool.hxx>
#include <GProp_GProps.hxx>
#include <Poly_Triangulation.hxx>
#include <Standard_Failure.hxx>
#include <Standard_Version.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Shape.hxx>
#include <gp_Ax2.hxx>
#include <gp_Pnt.hxx>

#include "test_part.h"

namespace scad {
namespace detail {

TopoDS_Shape makeTestPart() {
    const TopoDS_Shape block = BRepPrimAPI_MakeBox(30.0, 20.0, 10.0).Shape();
    const gp_Ax2 axis(gp_Pnt(15.0, 10.0, -1.0), gp::DZ());
    const TopoDS_Shape pin = BRepPrimAPI_MakeCylinder(axis, 5.0, 12.0).Shape();

    BRepAlgoAPI_Cut cut(block, pin);
    if (!cut.IsDone()) {
        throw Standard_Failure("Boolean cut failed");
    }
    return cut.Shape();
}

}  // namespace detail

using detail::makeTestPart;

std::string occtVersion() {
    return OCC_VERSION_COMPLETE;
}

CheckResult checkSolidModelling() {
    try {
        const TopoDS_Shape part = makeTestPart();

        GProp_GProps props;
        BRepGProp::VolumeProperties(part, props);
        const double volume = props.Mass();
        const double expected = 6000.0 - 250.0 * std::numbers::pi;

        std::ostringstream msg;
        msg.precision(2);
        msg << std::fixed << "Block with hole: " << volume << " mm3 (expected " << expected << ")";
        return {std::abs(volume - expected) < 0.01, msg.str()};
    } catch (const Standard_Failure& e) {
        return {false, std::string("OCCT error: ") + e.GetMessageString()};
    }
}

CheckResult checkMeshing() {
    try {
        const TopoDS_Shape part = makeTestPart();
        BRepMesh_IncrementalMesh mesher(part, 0.1, Standard_False, 0.5, Standard_True);
        if (!mesher.IsDone()) {
            return {false, "Meshing did not finish"};
        }

        int faces = 0;
        int triangles = 0;
        for (TopExp_Explorer it(part, TopAbs_FACE); it.More(); it.Next()) {
            TopLoc_Location loc;
            const Handle(Poly_Triangulation) tri = BRep_Tool::Triangulation(TopoDS::Face(it.Current()), loc);
            ++faces;
            if (!tri.IsNull()) {
                triangles += tri->NbTriangles();
            }
        }

        std::ostringstream msg;
        msg << faces << " faces, " << triangles << " triangles";
        return {faces == 7 && triangles > 0, msg.str()};
    } catch (const Standard_Failure& e) {
        return {false, std::string("OCCT error: ") + e.GetMessageString()};
    }
}

}  // namespace scad
