// Desktop test runner for the modelling core.
// Every new feature gets a reference check here (volume, face count, ...)
// so changes to the kernel never silently break old models.
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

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
    // Extrude: 40 x 20 plate with a 10 mm hole, 10 mm up from XY; then a
    // symmetric 6 mm round cut through it; then join a boss on XZ.
    {
        scad::Model shown;
        scad::designClear(shown);
        const std::vector<double> plate = {1, 2,
            0, 4, 0, 0, 40, 0, 40, 20, 0, 20,   // outline
            1, 20, 10, 5};                      // hole
        std::string err = scad::designExtrude(0, plate, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        bool ok = err.empty() && std::abs(shown.mesh.max[2] - 10) < 1e-3 && std::abs(shown.mesh.max[0] - 40) < 1e-3;
        std::printf("[%s] Extrude plate: %s z max %.2f\n", ok ? "PASS" : "FAIL", err.c_str(), shown.mesh.max[2]);
        if (!ok) ++failures;

        const std::vector<double> pin = {1, 1, 1, 5, 5, 3};
        err = scad::designExtrude(0, pin, 30, 0, true, false, scad::ExtrudeOperation::Cut, true, shown);
        ok = err.empty() && std::abs(shown.mesh.max[2] - 10) < 1e-3;
        std::printf("[%s] Cut through: %s\n", ok ? "PASS" : "FAIL", err.c_str());
        if (!ok) ++failures;

        const std::vector<double> boss = {1, 1, 1, 20, 5, 4};  // circle on XZ at x 20, z 5
        err = scad::designExtrude(1, boss, 8, 0, false, false, scad::ExtrudeOperation::Join, true, shown);
        ok = err.empty() && shown.mesh.min[1] < -7.99;  // XZ extrudes towards -Y
        std::printf("[%s] Join boss on XZ: %s y min %.2f\n", ok ? "PASS" : "FAIL", err.c_str(), shown.mesh.min[1]);
        if (!ok) ++failures;

        ok = scad::designUndo(shown) && shown.mesh.min[1] > -0.01;
        std::printf("[%s] Undo\n", ok ? "PASS" : "FAIL");
        if (!ok) ++failures;

        // Start offset: a 5 mm tall block starting 20 mm above XY.
        scad::designClear(shown);
        const std::vector<double> square = {1, 1, 0, 4, 0, 0, 10, 0, 10, 10, 0, 10};
        err = scad::designExtrude(0, square, 5, 20, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        ok = err.empty() && std::abs(shown.mesh.min[2] - 20) < 1e-3 && std::abs(shown.mesh.max[2] - 25) < 1e-3;
        std::printf("[%s] Start offset: z %.2f..%.2f %s\n", ok ? "PASS" : "FAIL", shown.mesh.min[2], shown.mesh.max[2], err.c_str());
        if (!ok) ++failures;

        // Offset is along the plane normal even when flipped: z 20 down to 15.
        err = scad::designExtrude(0, square, 5, 20, false, true, scad::ExtrudeOperation::NewBody, false, shown);
        ok = err.empty() && std::abs(shown.mesh.min[2] - 15) < 1e-3;
        std::printf("[%s] Offset + flip: z min %.2f\n", ok ? "PASS" : "FAIL", shown.mesh.min[2]);
        if (!ok) ++failures;

        // Project geometry round trip: save, clear, load, same size.
        const int firstId = scad::designComponents().front().id;
        err = scad::designSaveComponentBrep(firstId, "/tmp/scad_test.brep");
        scad::designClear(shown);
        const std::string loadErr = scad::designLoadComponents({{"Saved", "/tmp/scad_test.brep", true}}, 0, shown);
        ok = err.empty() && loadErr.empty() && std::abs(shown.mesh.max[2] - 25) < 1e-3;
        std::printf("[%s] BREP save/load: %s %s\n", ok ? "PASS" : "FAIL", err.c_str(), loadErr.c_str());
        if (!ok) ++failures;

        // Components: a second component gets the next extrude; hiding it
        // removes it from the view; deleting it is undoable.
        const int second = scad::designAddComponent("Lid", shown);
        const std::vector<double> lid = {1, 1, 0, 4, 0, 0, 10, 0, 10, 10, 0, 10};
        err = scad::designExtrude(0, lid, 3, 40, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        auto comps = scad::designComponents();
        ok = err.empty() && comps.size() == 2 && comps[1].bodies == 1 && comps[1].active && comps[0].bodies == 1 &&
             std::abs(shown.mesh.max[2] - 43) < 1e-3;
        std::printf("[%s] Second component extrude: %s\n", ok ? "PASS" : "FAIL", err.c_str());
        if (!ok) ++failures;
        scad::designSetComponentVisible(second, false, shown);
        ok = std::abs(shown.mesh.max[2] - 25) < 1e-3;
        std::printf("[%s] Hide component: z max %.2f\n", ok ? "PASS" : "FAIL", shown.mesh.max[2]);
        if (!ok) ++failures;
        ok = scad::designDeleteComponent(second, shown) && scad::designComponents().size() == 1 &&
             scad::designUndo(shown) && scad::designComponents().size() == 2;
        std::printf("[%s] Delete + undo component\n", ok ? "PASS" : "FAIL");
        if (!ok) ++failures;

        // Move: lift the lid component 10 mm and turn it 90 degrees about Z;
        // a further extrude on it follows the new placement.
        scad::designSetComponentVisible(second, true, shown);
        scad::designSetActiveComponent(second);
        err = scad::designMoveComponent(second, 0, 0, 10, 2, 90, true, shown);
        auto info = scad::designComponents()[1];
        ok = err.empty() && std::abs(shown.mesh.max[2] - 53) < 1e-3 && std::abs(info.placement[11] - 10) < 1e-9;
        std::printf("[%s] Move component: z max %.2f\n", ok ? "PASS" : "FAIL", shown.mesh.max[2]);
        if (!ok) ++failures;
        err = scad::designExtrude(0, lid, 2, 43, false, false, scad::ExtrudeOperation::Join, true, shown);
        ok = err.empty() && std::abs(shown.mesh.max[2] - 55) < 1e-3;
        std::printf("[%s] Extrude on moved component: z max %.2f %s\n", ok ? "PASS" : "FAIL", shown.mesh.max[2], err.c_str());
        if (!ok) ++failures;

        // Insert a saved component (the lid, raised 100 mm) as a new component.
        const int lidId = scad::designComponents()[1].id;
        err = scad::designSaveComponentBrep(lidId, "/tmp/scad_lid.brep");
        const std::vector<double> up = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 100};
        const std::size_t before = scad::designComponents().size();
        err += scad::designInsertBrepComponent("Inserted lid", {"/tmp/scad_lid.brep"}, up, shown);
        comps = scad::designComponents();
        ok = err.empty() && comps.size() == before + 1 && comps.back().bodies == 1 && !comps.back().active &&
             std::abs(shown.mesh.max[2] - 145) < 1e-3;
        std::printf("[%s] Insert design as component: z max %.2f %s\n", ok ? "PASS" : "FAIL", shown.mesh.max[2], err.c_str());
        if (!ok) ++failures;
    }
    return failures == 0 ? 0 : 1;
}
