#include <deque>
#include <vector>

#include "scad/core.h"

#if SCAD_WITH_PLANEGCS
#include "GCS.h"
#endif

namespace scad {

SketchResult solveSketch(std::vector<double>& params,
                         const std::vector<int>& constraints,
                         const std::vector<double>& values) {
    SketchResult result;
#if SCAD_WITH_PLANEGCS
    const std::size_t count = constraints.size() / 5;
    if (values.size() < count) {
        result.status = 1;
        return result;
    }

    // Working copies the solver can point into; std::deque keeps addresses stable.
    std::vector<double> work = params;
    std::vector<double> constants(values.begin(), values.begin() + long(count));
    std::deque<GCS::Point> points;
    std::deque<GCS::Circle> circles;
    auto point = [&](int i) -> GCS::Point& {
        points.emplace_back();
        points.back().x = &work[std::size_t(i)];
        points.back().y = &work[std::size_t(i) + 1];
        return points.back();
    };
    auto valid = [&](int i, int span) { return i >= 0 && std::size_t(i + span) <= work.size(); };

    GCS::System sys;
    for (std::size_t k = 0; k < count; ++k) {
        const int type = constraints[5 * k];
        const int a = constraints[5 * k + 1];
        const int b = constraints[5 * k + 2];
        const int tag = int(k) + 1;  // tag 0 would hide it from conflict reports
        double* value = &constants[k];
        switch (SketchConstraint(type)) {
            case SketchConstraint::Coincident:
                if (valid(a, 2) && valid(b, 2)) sys.addConstraintP2PCoincident(point(a), point(b), tag);
                break;
            case SketchConstraint::Horizontal:
                if (valid(a, 2) && valid(b, 2)) sys.addConstraintHorizontal(point(a), point(b), tag);
                break;
            case SketchConstraint::Vertical:
                if (valid(a, 2) && valid(b, 2)) sys.addConstraintVertical(point(a), point(b), tag);
                break;
            case SketchConstraint::Distance:
                if (valid(a, 2) && valid(b, 2)) sys.addConstraintP2PDistance(point(a), point(b), value, tag);
                break;
            case SketchConstraint::Angle:
                if (valid(a, 2) && valid(b, 2)) sys.addConstraintP2PAngle(point(a), point(b), value, 0.0, tag);
                break;
            case SketchConstraint::Radius:
                if (valid(a, 2) && valid(b, 1)) {
                    circles.emplace_back();
                    circles.back().center = point(a);
                    circles.back().rad = &work[std::size_t(b)];
                    sys.addConstraintCircleRadius(circles.back(), value, tag);
                }
                break;
            case SketchConstraint::FixX:
                if (valid(a, 2)) sys.addConstraintCoordinateX(point(a), value, tag);
                break;
            case SketchConstraint::FixY:
                if (valid(a, 2)) sys.addConstraintCoordinateY(point(a), value, tag);
                break;
        }
    }

    std::vector<double*> unknowns;
    unknowns.reserve(work.size());
    for (double& v : work) unknowns.push_back(&v);
    sys.declareUnknowns(unknowns);
    sys.initSolution();
    result.degreesOfFreedom = sys.diagnose();

    if (sys.hasConflicting()) {
        std::vector<int> tags;
        sys.getConflicting(tags);
        for (int t : tags) result.conflicting.push_back(t - 1);
        result.status = 2;
        return result;
    }

    const int status = sys.solve();
    if (status == GCS::Success || status == GCS::Converged) {
        sys.applySolution();
        params = work;
        result.status = 0;
    } else {
        sys.undoSolution();
        result.status = 1;
    }
#else
    (void)params; (void)constraints; (void)values;
    result.status = 1;
#endif
    return result;
}

}  // namespace scad
