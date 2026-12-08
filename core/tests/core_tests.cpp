// Desktop test runner for the modelling core.
// Every new feature gets a reference check here (volume, face count, ...)
// so changes to the kernel never silently break old models.
#include <cstdio>

#include "scad/core.h"

int main() {
    struct Named {
        const char* name;
        scad::CheckResult (*run)();
    };
    const Named checks[] = {
        {"Solid modelling", scad::checkSolidModelling},
        {"Meshing", scad::checkMeshing},
        {"Sketch solver", scad::checkSketchSolver},
    };

    std::printf("Open CASCADE %s\n", scad::occtVersion().c_str());
    int failures = 0;
    for (const auto& c : checks) {
        const scad::CheckResult r = c.run();
        std::printf("[%s] %s: %s\n", r.ok ? "PASS" : "FAIL", c.name, r.message.c_str());
        if (!r.ok) ++failures;
    }
    const scad::Mesh mesh = scad::tessellateTestPart();
    const bool meshOk = !mesh.indices.empty() && mesh.max[0] - mesh.min[0] > 29.99;
    std::printf("[%s] Viewport mesh: %zu vertices, %zu triangles\n", meshOk ? "PASS" : "FAIL",
                mesh.vertices.size() / scad::Mesh::kFloatsPerVertex, mesh.indices.size() / 3);
    if (!meshOk) ++failures;

    const scad::Model model = scad::testPartModel();
    const bool edgesOk = model.edges.size() >= 6 * 12;  // at least 12 box edges
    std::printf("[%s] Edges: %zu segments\n", edgesOk ? "PASS" : "FAIL", model.edges.size() / 6);
    if (!edgesOk) ++failures;
    return failures == 0 ? 0 : 1;
}
