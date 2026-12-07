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
    return failures == 0 ? 0 : 1;
}
