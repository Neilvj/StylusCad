#include <cmath>
#include <limits>
#include <string>
#include <vector>

#include <BRepAdaptor_Curve.hxx>
#include <BRepAdaptor_Surface.hxx>
#include <BRepAlgoAPI_Common.hxx>
#include <BRepBuilderAPI_MakeVertex.hxx>
#include <BRepExtrema_DistShapeShape.hxx>
#include <BRepGProp.hxx>
#include <BRep_Tool.hxx>
#include <GProp_GProps.hxx>
#include <IntCurvesFace_ShapeIntersector.hxx>
#include <Precision.hxx>
#include <Standard_Failure.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Edge.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Vertex.hxx>
#include <gp_Ax3.hxx>
#include <gp_Cylinder.hxx>
#include <gp_Lin.hxx>

#include "design_state.h"
#include "scad/core.h"

namespace scad {
namespace {

double distance(const TopoDS_Shape& a, const TopoDS_Shape& b) {
    BRepExtrema_DistShapeShape d(a, b);
    return d.IsDone() ? d.Value() : std::numeric_limits<double>::max();
}

// A frame for joints: origin and axis (Z); X is picked to keep things stable.
gp_Ax3 frame(const gp_Pnt& origin, const gp_Dir& axis) {
    // Prefer world X for the frame's X, else world Y (when the axis is along X).
    const gp_Dir ref = std::abs(axis.Dot(gp_Dir(1, 0, 0))) < 0.9 ? gp_Dir(1, 0, 0) : gp_Dir(0, 1, 0);
    const gp_Vec x = gp_Vec(ref) - gp_Vec(axis) * gp_Vec(ref).Dot(gp_Vec(axis));
    return gp_Ax3(origin, axis, gp_Dir(x));
}

// Frame -> world placement of a frame (the inverse of SetTransformation).
gp_Trsf frameToWorld(const gp_Ax3& a) {
    gp_Trsf t;
    t.SetTransformation(a);
    return t.Inverted();
}

}  // namespace

PickResult designPick(const double origin[3], const double direction[3], double toleranceMm) {
    PickResult r;
    gp_Trsf placement;
    try {
        const gp_Lin ray(gp_Pnt(origin[0], origin[1], origin[2]), gp_Dir(direction[0], direction[1], direction[2]));
        double best = std::numeric_limits<double>::max();
        TopoDS_Face hitFace;
        gp_Pnt hit;
        double u = 0, v = 0;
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
                    u = inter.UParameter(i);
                    v = inter.VParameter(i);
                    r.componentId = c.id;
                    placement = c.placement;
                }
            }
        }
        if (r.componentId == 0) return r;

        // Surface normal at the hit, pointing out of the solid.
        BRepAdaptor_Surface surface(hitFace);
        gp_Pnt p;
        gp_Vec du, dv;
        surface.D1(u, v, p, du, dv);
        gp_Vec nv = du.Crossed(dv);
        gp_Dir normal = nv.Magnitude() > 1e-12 ? gp_Dir(nv) : gp_Dir(0, 0, 1);
        if (hitFace.Orientation() == TopAbs_REVERSED) normal.Reverse();

        gp_Pnt originW = hit;
        gp_Dir axisW = normal;
        r.kind = PickKind::Face;

        const TopoDS_Vertex hitVertex = BRepBuilderAPI_MakeVertex(hit).Vertex();
        // A corner close to the tap wins, then an edge, then the face itself.
        TopoDS_Vertex nearVertex;
        double vertexDist = toleranceMm;
        for (TopExp_Explorer it(hitFace, TopAbs_VERTEX); it.More(); it.Next()) {
            const double d = BRep_Tool::Pnt(TopoDS::Vertex(it.Current())).Distance(hit);
            if (d < vertexDist) { vertexDist = d; nearVertex = TopoDS::Vertex(it.Current()); }
        }
        TopoDS_Edge nearEdge;
        double edgeDist = toleranceMm;
        for (TopExp_Explorer it(hitFace, TopAbs_EDGE); it.More(); it.Next()) {
            const double d = distance(hitVertex, it.Current());
            if (d < edgeDist) { edgeDist = d; nearEdge = TopoDS::Edge(it.Current()); }
        }

        if (!nearVertex.IsNull()) {
            originW = BRep_Tool::Pnt(nearVertex);
            r.kind = PickKind::Vertex;
        } else if (!nearEdge.IsNull()) {
            BRepAdaptor_Curve curve(nearEdge);
            if (curve.GetType() == GeomAbs_Circle) {
                const gp_Circ circle = curve.Circle();
                originW = circle.Location();
                axisW = circle.Axis().Direction();
                if (axisW.Dot(normal) < 0) axisW.Reverse();
                r.kind = PickKind::CircleCentre;
            } else {
                originW = curve.Value((curve.FirstParameter() + curve.LastParameter()) / 2);
                r.kind = PickKind::EdgeMiddle;
            }
        } else if (surface.GetType() == GeomAbs_Cylinder) {
            // The axis of a round hole or pin, level with the tap.
            const gp_Ax1 axis = surface.Cylinder().Axis();
            const gp_Vec along(axis.Direction());
            originW = axis.Location().Translated(along * gp_Vec(axis.Location(), hit).Dot(along));
            axisW = axis.Direction();
            r.kind = PickKind::CylinderAxis;
        } else if (surface.GetType() == GeomAbs_Plane) {
            GProp_GProps props;
            BRepGProp::SurfaceProperties(hitFace, props);
            originW = props.CentreOfMass();
            r.kind = PickKind::FaceCentre;
        }

        // Also in component coordinates, so joints survive later moves.
        const gp_Trsf toLocal = placement.Inverted();
        const gp_Pnt originL = originW.Transformed(toLocal);
        const gp_Dir axisL = axisW.Transformed(toLocal);
        const double w[6] = {originW.X(), originW.Y(), originW.Z(), axisW.X(), axisW.Y(), axisW.Z()};
        const double l[6] = {originL.X(), originL.Y(), originL.Z(), axisL.X(), axisL.Y(), axisL.Z()};
        for (int k = 0; k < 6; ++k) { r.world[k] = w[k]; r.local[k] = l[k]; }
        r.found = true;
    } catch (const Standard_Failure&) {
        r.found = false;
    }
    return r;
}

std::string designJoint(int movingId, const double movingFrame[6], int fixedId, const double fixedFrame[6],
                        JointType type, bool flip, double value, bool commit, Model& out) {
    try {
        if (movingId == fixedId) return "Pick points on two different components.";
        gp_Trsf movingPlacement, fixedPlacement;
        if (!detail::designPlacementOf(movingId, movingPlacement) || !detail::designPlacementOf(fixedId, fixedPlacement)) {
            return "One of the components no longer exists.";
        }
        const gp_Ax3 a = frame(gp_Pnt(movingFrame[0], movingFrame[1], movingFrame[2]),
                               gp_Dir(movingFrame[3], movingFrame[4], movingFrame[5]));
        // Where it goes, in the world: the fixed frame, facing back at it
        // (mated, like a lid on a box) unless flipped.
        const gp_Pnt fixedOrigin = gp_Pnt(fixedFrame[0], fixedFrame[1], fixedFrame[2]).Transformed(fixedPlacement);
        gp_Dir fixedAxis = gp_Dir(fixedFrame[3], fixedFrame[4], fixedFrame[5]).Transformed(fixedPlacement);
        gp_Ax3 target = frame(fixedOrigin, fixedAxis);
        if (!flip) target = gp_Ax3(fixedOrigin, fixedAxis.Reversed(), target.XDirection());

        // Joint motion along / about the fixed axis.
        gp_Trsf motion;
        if (type == JointType::Revolute) {
            motion.SetRotation(gp_Ax1(fixedOrigin, fixedAxis), value * M_PI / 180.0);
        } else {
            motion.SetTranslation(gp_Vec(fixedAxis) * value);  // rigid offset, or slider distance
        }

        // placement * frameToWorld(a) == motion * frameToWorld(target)
        gp_Trsf toA;
        toA.SetTransformation(a);
        const gp_Trsf placement = motion * frameToWorld(target) * toA;
        return detail::designSetPlacement(movingId, placement, commit, out);
    } catch (const Standard_Failure& e) {
        return std::string("Open CASCADE error: ") + e.GetMessageString();
    }
}

std::vector<Overlap> designCheckFit() {
    std::vector<Overlap> out;
    const auto comps = detail::designPlacedComponents();
    for (std::size_t i = 0; i < comps.size(); ++i) {
        for (std::size_t j = i + 1; j < comps.size(); ++j) {
            try {
                BRepAlgoAPI_Common common(comps[i].shape, comps[j].shape);
                if (!common.IsDone() || common.Shape().IsNull()) continue;
                GProp_GProps props;
                BRepGProp::VolumeProperties(common.Shape(), props);
                if (props.Mass() > 1e-3) out.push_back({comps[i].name, comps[j].name, props.Mass()});
            } catch (const Standard_Failure&) {
                // A pair that can't be compared is skipped.
            }
        }
    }
    return out;
}

}  // namespace scad
