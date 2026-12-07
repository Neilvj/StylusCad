#include "scad/core.h"

#include <cmath>
#include <sstream>
#include <vector>

#if SCAD_WITH_PLANEGCS
#include "GCS.h"
#endif

namespace scad {

CheckResult checkSketchSolver() {
#if SCAD_WITH_PLANEGCS
    // Unknowns start away from the answer so the solver has work to do.
    double ax = 3.0, ay = -2.0;
    double bx = 20.0, by = 7.0;
    double zero = 0.0;
    double distance = 50.0;

    GCS::Point a;
    a.x = &ax;
    a.y = &ay;
    GCS::Point b;
    b.x = &bx;
    b.y = &by;

    GCS::System sys;
    sys.addConstraintCoordinateX(a, &zero);
    sys.addConstraintCoordinateY(a, &zero);
    sys.addConstraintHorizontal(a, b);
    sys.addConstraintP2PDistance(a, b, &distance);

    std::vector<double*> unknowns{&ax, &ay, &bx, &by};
    sys.declareUnknowns(unknowns);
    sys.initSolution();
    const int status = sys.solve();
    sys.applySolution();

    // Distance alone allows B on either side of A; accept +50 or -50.
    const bool ok = status == GCS::Success && std::abs(ax) < 1e-9 && std::abs(ay) < 1e-9 &&
                    std::abs(std::abs(bx) - 50.0) < 1e-9 && std::abs(by) < 1e-9;

    std::ostringstream msg;
    msg.precision(3);
    msg << std::fixed << "B solved to (" << bx << ", " << by << ")";
    return {ok, msg.str()};
#else
    return {false, "PlaneGCS not built (SCAD_WITH_PLANEGCS=OFF)"};
#endif
}

}  // namespace scad
