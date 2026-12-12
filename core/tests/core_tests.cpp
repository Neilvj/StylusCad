// Desktop test runner for the modelling core.
// Every new feature gets a reference check here (volume, face count, ...)
// so changes to the kernel never silently break old models.
#include <cmath>
#include <cstdio>
#include <string>
#include <vector>

#include "scad/core.h"
#include "../src/design_state.h"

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

        // Joints: a fresh assembly with a 40x40x10 base and a 10x10x5 block.
        scad::designClear(shown);
        const std::vector<double> base = {1, 1, 0, 4, 0, 0, 40, 0, 40, 40, 0, 40};
        scad::designExtrude(0, base, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        const int baseId = scad::designComponents()[0].id;
        const int blockId = scad::designAddComponent("Block", shown);
        const std::vector<double> block = {1, 1, 0, 4, 100, 0, 110, 0, 110, 10, 100, 10};
        scad::designExtrude(0, block, 5, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);

        // Pick the base's top face (straight down at its middle) and the
        // block's bottom face (straight up from below).
        const double down[3] = {0, 0, -1}, up3[3] = {0, 0, 1};
        const double above[3] = {20, 20, 100}, below[3] = {105, 5, -100};
        const scad::PickResult top = scad::designPick(above, down, 0.5);
        const scad::PickResult bottom = scad::designPick(below, up3, 0.5);
        ok = top.found && top.componentId == baseId && top.kind == scad::PickKind::FaceCentre &&
             std::abs(top.world[2] - 10) < 1e-6 && std::abs(top.world[5] - 1) < 1e-6 &&
             bottom.found && bottom.componentId == blockId && std::abs(bottom.world[5] + 1) < 1e-6;
        std::printf("[%s] Pick faces: top (%.1f, %.1f, %.1f) kind %d, bottom normal z %.1f\n", ok ? "PASS" : "FAIL",
                    top.world[0], top.world[1], top.world[2], int(top.kind), bottom.world[5]);
        if (!ok) ++failures;

        // Rigid: the block sits centred on the base: x 15..25, z 10..15.
        err = scad::designJoint(blockId, bottom.local, baseId, top.local, scad::JointType::Rigid, false, 0, true, shown);
        ok = err.empty() && std::abs(shown.mesh.max[2] - 15) < 1e-3 && std::abs(shown.mesh.min[2]) < 1e-3;
        auto blockInfo = scad::designComponents()[1];
        ok = ok && std::abs(blockInfo.placement[3] - (-85)) < 1e-6 && std::abs(blockInfo.placement[11] - 10) < 1e-6;
        std::printf("[%s] Rigid joint: block moved by (%.1f, %.1f, %.1f) %s\n", ok ? "PASS" : "FAIL",
                    blockInfo.placement[3], blockInfo.placement[7], blockInfo.placement[11], err.c_str());
        if (!ok) ++failures;

        auto fit = scad::designCheckFit();
        ok = fit.empty();
        std::printf("[%s] Fit check, touching only: %zu overlaps\n", ok ? "PASS" : "FAIL", fit.size());
        if (!ok) ++failures;

        // Slider -2 mm: the block sinks 2 mm into the base, 10x10x2 = 200 mm3.
        err = scad::designJoint(blockId, bottom.local, baseId, top.local, scad::JointType::Slider, false, -2, true, shown);
        fit = scad::designCheckFit();
        ok = err.empty() && fit.size() == 1 && std::abs(fit[0].volume - 200) < 1e-3;
        std::printf("[%s] Fit check, 2 mm overlap: %.1f mm3\n", ok ? "PASS" : "FAIL", fit.empty() ? 0.0 : fit[0].volume);
        if (!ok) ++failures;

        // Revolute 90 degrees about the base's top-face axis: still 10x10, same height.
        err = scad::designJoint(blockId, bottom.local, baseId, top.local, scad::JointType::Revolute, false, 90, true, shown);
        ok = err.empty() && std::abs(shown.mesh.max[2] - 15) < 1e-3;
        std::printf("[%s] Revolute joint: %s\n", ok ? "PASS" : "FAIL", err.c_str());
        if (!ok) ++failures;

        // STEP export keeps both components; reading it back gives 2 bodies.
        err = scad::designExportStep("/tmp/scad_assembly.step");
        scad::Model back;
        const std::string readErr = scad::loadModelFile("/tmp/scad_assembly.step", back);
        ok = err.empty() && readErr.empty() && scad::designBodyCount() == 2 &&
             std::abs(back.mesh.max[2] - 15) < 1e-2;
        std::printf("[%s] STEP assembly round trip: %d bodies %s %s\n", ok ? "PASS" : "FAIL", scad::designBodyCount(),
                    err.c_str(), readErr.c_str());
        if (!ok) ++failures;
    }

    // ---- Revolve, arcs, sketch on a face, fillet, chamfer, hole, shell, pattern, measure ----
    {
        scad::Model shown;
        auto report = [&](bool ok, const char* name, double value, const std::string& err) {
            std::printf("[%s] %s: %.2f %s\n", ok ? "PASS" : "FAIL", name, value, err.c_str());
            if (!ok) ++failures;
        };
        auto near = [](double a, double b, double tol = 0.05) { return std::abs(a - b) < tol; };

        // Sweep a 2 x 2 square up a 20 mm path (XZ plane): an 80 mm3 bar.
        {
            scad::designClear(shown);
            const int sid = scad::designComponents()[0].id;
            const std::vector<double> small = {1, 1, 0, 4, -1, -1, 1, -1, 1, 1, -1, 1};
            const std::vector<double> path = {0, 0, 1, 0, 0, 20};
            const std::string e = scad::designSweep(scad::standardSketchFrame(0), small, scad::standardSketchFrame(1), path,
                                                    scad::ExtrudeOperation::NewBody, true, shown);
            report(e.empty() && near(scad::designComponentVolume(sid), 80, 0.5), "Sweep bar volume", scad::designComponentVolume(sid), e);
        }
        // Loft a 10 x 10 square at z 0 to a 4 x 4 square at z 10: a frustum of 520 mm3.
        {
            scad::designClear(shown);
            const int lid = scad::designComponents()[0].id;
            const std::vector<double> big = {1, 1, 0, 4, -5, -5, 5, -5, 5, 5, -5, 5};
            const std::vector<double> top = {1, 1, 0, 4, -2, -2, 2, -2, 2, 2, -2, 2};
            scad::SketchFrame up = scad::standardSketchFrame(0);
            up.o[2] = 10;
            const std::string e = scad::designLoft({scad::standardSketchFrame(0), up}, {big, top}, scad::ExtrudeOperation::NewBody, true, shown);
            report(e.empty() && near(scad::designComponentVolume(lid), 520, 1), "Loft frustum volume", scad::designComponentVolume(lid), e);
        }
        // Mirror a 10 mm cube (x 0..10) through YZ, joined: one 2000 mm3 body.
        {
            scad::designClear(shown);
            const int mid = scad::designComponents()[0].id;
            const std::vector<double> sq = {1, 1, 0, 4, 0, 0, 10, 0, 10, 10, 0, 10};
            scad::designExtrude(0, sq, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
            scad::Ref body{};
            body.componentId = mid; body.point[0] = 5; body.point[1] = 5; body.point[2] = 5;
            const std::string e = scad::designMirror(mid, body, scad::standardSketchFrame(2), true, true, shown);
            report(e.empty() && near(scad::designComponentVolume(mid), 2000, 1) && scad::designComponents()[0].bodies == 1,
                   "Mirror joined volume", scad::designComponentVolume(mid), e);
        }
        // A fillet too big for its edge: the message suggests a size that works.
        {
            scad::designClear(shown);
            const int fid = scad::designComponents()[0].id;
            const std::vector<double> sq = {1, 1, 0, 4, 0, 0, 10, 0, 10, 10, 0, 10};
            scad::designExtrude(0, sq, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
            std::vector<scad::Ref> edges(2);
            edges[0].componentId = fid; edges[0].kind = scad::RefKind::Edge; edges[0].point[0] = 5;
            edges[1].componentId = fid; edges[1].kind = scad::RefKind::Edge; edges[1].point[0] = 5; edges[1].point[2] = 10;
            const std::string e = scad::designFillet(fid, edges, 8, false, shown);
            report(e.find("About") != std::string::npos, "Fillet too big gives a size", 0, e);
        }
        // Print orientation: an L-shaped bracket standing on its end is suggested lying flat.
        {
            scad::designClear(shown);
            const std::vector<double> ell = {1, 1, 0, 6, 0, 0, 40, 0, 40, 5, 5, 5, 5, 30, 0, 30};
            scad::designExtrude(0, ell, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
            double rot[9], over = -1;
            const bool ok = scad::designPrintSuggest(45, rot, over);
            report(ok && over < 1, "Print orientation suggestion, overhang left", over, "");
        }
        // An STL-style cube mesh made solid: 1000 mm3 with 6 faces.
        {
            scad::Model m;
            const float c[8][3] = {{0,0,0},{10,0,0},{10,10,0},{0,10,0},{0,0,10},{10,0,10},{10,10,10},{0,10,10}};
            for (auto& p : c) for (float f : {p[0], p[1], p[2], 0.f, 0.f, 1.f, 0.f}) m.mesh.vertices.push_back(f);
            m.mesh.indices = {0,2,1, 0,3,2, 4,5,6, 4,6,7, 0,1,5, 0,5,4, 1,2,6, 1,6,5, 2,3,7, 2,7,6, 3,0,4, 3,4,7};
            scad::detail::designSetMesh(m);
            const std::string e = scad::designMeshToSolid(shown);
            const double v = scad::designComponentVolume(scad::designComponents()[0].id);
            report(e.empty() && near(std::abs(v), 1000, 1), "Mesh to solid volume", v, e);
        }

        // Revolve a 10x10 square at radius 10..20 round Z: a ring.
        scad::designClear(shown);
        int id = scad::designComponents()[0].id;
        const std::vector<double> square = {1, 1, 0, 4, 10, 0, 20, 0, 20, 10, 10, 10};
        const double zAxis[4] = {0, 0, 0, 1};
        std::string err = scad::designRevolve(scad::standardSketchFrame(1), square, zAxis, 360,
                                              scad::ExtrudeOperation::NewBody, true, shown);
        double vol = scad::designComponentVolume(id);
        report(err.empty() && near(vol, M_PI * 300 * 10, 0.5), "Revolve ring volume", vol, err);

        // A D shape with an arc, extruded 10.
        scad::designClear(shown);
        id = scad::designComponents()[0].id;
        const std::vector<double> dshape = {1, 1, 2, 4, 0, 0, 0, 20, 0, 1, 30, 10, 20, 20, 0, 0, 20, 0, 0, 0};
        err = scad::designExtrude(0, dshape, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        vol = scad::designComponentVolume(id);
        report(err.empty() && near(vol, (400 + M_PI * 50) * 10, 0.5), "Arc profile volume", vol, err);

        // 40 x 40 x 10 block for the rest.
        scad::designClear(shown);
        id = scad::designComponents()[0].id;
        const std::vector<double> base = {1, 1, 0, 4, 0, 0, 40, 0, 40, 40, 0, 40};
        scad::designExtrude(0, base, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        const int cpBlock = scad::designCheckpoint();

        // Select the top face and sketch a circle on it.
        const double down[3] = {0, 0, -1};
        const double above[3] = {20, 20, 100};
        scad::SelectResult top = scad::designSelect(above, down, 0.5, 1);
        bool ok = top.found && top.planar && near(top.plane.o[2], 10) && near(top.normal[2], 1);
        report(ok, "Select top face as sketch plane, origin z", top.plane.o[2], "");
        const std::vector<double> circle = {1, 1, 1, 20, 20, 5};
        err = scad::designExtrudeOn(top.plane, circle, 5, 0, false, false, scad::ExtrudeOperation::Join, true, shown);
        report(err.empty() && near(shown.mesh.max[2], 15, 1e-3), "Extrude on a face, top z", shown.mesh.max[2], err);

        // Back to the plain block.
        scad::designRestoreCheckpoint(cpBlock, shown);
        vol = scad::designComponentVolume(id);
        report(near(vol, 16000), "Checkpoint restore volume", vol, "");

        // Measure top to bottom face.
        const double up[3] = {0, 0, 1}, below[3] = {20, 20, -100};
        scad::SelectResult bottom = scad::designSelect(below, up, 0.5, 1);
        scad::Measurement m = scad::designMeasure({top.ref, bottom.ref});
        ok = m.text.find("Distance 10 mm") != std::string::npos && m.text.find("parallel") != std::string::npos;
        report(ok, ("Measure faces: " + m.text.substr(0, m.text.find('\n'))).c_str(), 10, "");

        // Fillet the front top edge (y = 0, z = 10), r 2.
        const double nearEdge[3] = {20, 0.5, 100};
        scad::SelectResult edge = scad::designSelect(nearEdge, down, 0.5, 2);
        ok = edge.found && edge.ref.kind == scad::RefKind::Edge && near(edge.ref.point[1], 0) && near(edge.ref.point[2], 10);
        report(ok, "Select edge y", edge.ref.point[1], "");
        err = scad::designFillet(id, {edge.ref}, 2, true, shown);
        vol = scad::designComponentVolume(id);
        report(err.empty() && near(vol, 16000 - (4 - M_PI) * 40, 0.5), "Fillet volume", vol, err);

        // Chamfer the back top edge (y = 40), 2 mm: removes 2*2/2*40 = 80.
        const double backEdge[3] = {20, 39.5, 100};
        scad::SelectResult edge2 = scad::designSelect(backEdge, down, 0.5, 2);
        err = scad::designChamfer(id, {edge2.ref}, 2, true, shown);
        const double vol2 = scad::designComponentVolume(id);
        report(err.empty() && near(vol - vol2, 80, 0.5), "Chamfer removed", vol - vol2, err);

        // Through hole, 10 mm, in the middle of the top.
        const double point[3] = {20, 20, 10}, normal[3] = {0, 0, 1};
        err = scad::designHole(id, point, normal, 10, 0, 0, 0, true, shown);
        const double vol3 = scad::designComponentVolume(id);
        report(err.empty() && near(vol2 - vol3, M_PI * 25 * 10, 0.5), "Hole removed", vol2 - vol3, err);

        // Shell the plain block, top face open, 2 mm walls.
        scad::designRestoreCheckpoint(cpBlock, shown);
        err = scad::designShell(id, {top.ref}, 2, true, shown);
        vol = scad::designComponentVolume(id);
        report(err.empty() && near(vol, 16000 - 36 * 36 * 8, 1), "Shell volume", vol, err);

        // Pattern a 10 mm cube 3 times along X, 20 apart: 3 bodies to x = 50.
        scad::designClear(shown);
        id = scad::designComponents()[0].id;
        const std::vector<double> cube = {1, 1, 0, 4, 0, 0, 10, 0, 10, 10, 0, 10};
        scad::designExtrude(0, cube, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        scad::Ref body;
        body.componentId = id;
        body.point[0] = 5; body.point[1] = 5; body.point[2] = 10;
        err = scad::designPattern(id, body, 0, 0, 3, 20, false, true, shown);
        report(err.empty() && scad::designComponents()[0].bodies == 3 && near(shown.mesh.max[0], 50, 1e-3),
               "Pattern bodies, max x", shown.mesh.max[0], err);

        // Circular: 4 copies round Z of a cube at x 20..30: 4 bodies, spread to x -30.
        scad::designClear(shown);
        id = scad::designComponents()[0].id;
        const std::vector<double> cube2 = {1, 1, 0, 4, 20, 0, 30, 0, 30, 10, 20, 10};
        scad::designExtrude(0, cube2, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        body.point[0] = 25;
        err = scad::designPattern(id, body, 1, 2, 4, 360, false, true, shown);
        report(err.empty() && scad::designComponents()[0].bodies == 4 && near(shown.mesh.min[0], -30, 1e-3),
               "Circular pattern, min x", shown.mesh.min[0], err);

        // Batch: several commits are one undo step.
        scad::designBeginBatch();
        scad::designExtrude(0, cube, 10, 20, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        scad::designExtrude(0, cube, 10, 40, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        scad::designEndBatch();
        scad::designUndo(shown);
        report(scad::designComponents()[0].bodies == 4, "Batch undo, bodies", scad::designComponents()[0].bodies, "");

        // Undo to a mark: two commits after the mark go back together; nothing more after that.
        const long mark = scad::designUndoMark();
        scad::designExtrude(0, cube, 10, 20, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        scad::designExtrude(0, cube, 10, 40, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        const int back = scad::designUndoTo(mark, shown);
        const int again = scad::designUndoTo(mark, shown);
        report(back == 1 && again == 0 && scad::designComponents()[0].bodies == 4, "Undo to mark, bodies",
               scad::designComponents()[0].bodies, "");

        // Spline piece in a profile: a 10 x 10 square whose top bulges up (cubic curve).
        {
            scad::designClear(shown);
            const std::vector<double> bulge = {1, 1, 2, 4, 0, 0, 0, 10, 0, 0, 10, 10, 2, 7, 13, 3, 13, 0, 10, 0, 0, 0};
            const std::string e = scad::designExtrude(0, bulge, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
            const double v = scad::designComponentVolume(scad::designComponents()[0].id);
            report(e.empty() && v > 1150 && v < 1300, "Spline profile volume", v, e);
        }
    }

    // ---- New sketch constraints ----
    {
        // Line (0,0)-(10,0) fixed; circle centre (5,3) fixed; tangent sets the radius to 3.
        std::vector<double> params = {0, 0, 10, 0, 5, 3, 1};
        std::vector<int> cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 7, 2, 0, 0, 0, 8, 2, 0, 0, 0,
                                 7, 4, 0, 0, 0, 8, 4, 0, 0, 0, 14, 0, 2, 4, 6};
        std::vector<double> vals = {0, 0, 10, 0, 5, 3, 0};
        scad::SketchResult r = scad::solveSketch(params, cons, vals);
        bool ok = r.status == 0 && std::abs(params[6] - 3) < 1e-6;
        std::printf("[%s] Tangent constraint: radius %.3f\n", ok ? "PASS" : "FAIL", params[6]);
        if (!ok) ++failures;

        // Line 1 fixed horizontal; line 2 from fixed (0,5) made parallel and equal length.
        params = {0, 0, 10, 0, 0, 5, 3, 9};
        cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 7, 2, 0, 0, 0, 8, 2, 0, 0, 0, 7, 4, 0, 0, 0, 8, 4, 0, 0, 0,
                10, 0, 2, 4, 6, 12, 0, 2, 4, 6};
        vals = {0, 0, 10, 0, 0, 5, 0, 0};
        r = scad::solveSketch(params, cons, vals);
        ok = r.status == 0 && std::abs(params[7] - 5) < 1e-6 && std::abs(std::abs(params[6]) - 10) < 1e-6;
        std::printf("[%s] Parallel + equal: end (%.3f, %.3f)\n", ok ? "PASS" : "FAIL", params[6], params[7]);
        if (!ok) ++failures;

        // Arc: centre fixed at origin, start fixed at (10,0), end on the circle and on x = 0 line... end (0, ?) via FixX.
        params = {0, 0, 10, 0, 1, 7, 5};
        cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 7, 2, 0, 0, 0, 8, 2, 0, 0, 0, 7, 4, 0, 0, 0,
                9, 2, 0, 6, 0, 9, 4, 0, 6, 0};
        vals = {0, 0, 10, 0, 0, 0, 0};
        r = scad::solveSketch(params, cons, vals);
        ok = r.status == 0 && std::abs(params[5] - 10) < 1e-6 && std::abs(params[6] - 10) < 1e-6;
        std::printf("[%s] Arc points on circle: end y %.3f, radius %.3f\n", ok ? "PASS" : "FAIL", params[5], params[6]);
        if (!ok) ++failures;

        // Horizontal and vertical distance between two points: (0,0) fixed, other point 10 right, 5 down.
        params = {0, 0, 3, 7};
        cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 18, 0, 2, 0, 0, 19, 0, 2, 0, 0};
        vals = {0, 0, 10, -5};
        r = scad::solveSketch(params, cons, vals);
        ok = r.status == 0 && std::abs(params[2] - 10) < 1e-6 && std::abs(params[3] + 5) < 1e-6 && r.degreesOfFreedom == 0;
        std::printf("[%s] Horizontal/vertical distance: (%.3f, %.3f)\n", ok ? "PASS" : "FAIL", params[2], params[3]);
        if (!ok) ++failures;

        // Angle between two lines: line 1 fixed along +X; line 2 from the origin, length fixed, at 30 degrees to it.
        params = {0, 0, 10, 0, 0, 0, 5, 5};
        cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 7, 2, 0, 0, 0, 8, 2, 0, 0, 0, 7, 4, 0, 0, 0, 8, 4, 0, 0, 0,
                4, 4, 6, 0, 0, 20, 0, 2, 4, 6};
        vals = {0, 0, 10, 0, 0, 0, 10, 3.14159265358979 / 6};
        r = scad::solveSketch(params, cons, vals);
        ok = r.status == 0 && std::abs(params[6] - 8.660254) < 1e-4 && std::abs(params[7] - 5) < 1e-4;
        std::printf("[%s] Angle between lines: end (%.3f, %.3f)\n", ok ? "PASS" : "FAIL", params[6], params[7]);
        if (!ok) ++failures;

        // Point to line distance: line along X fixed, point x fixed at 3, 4 mm from the line.
        params = {0, 0, 10, 0, 3, 9};
        cons = {7, 0, 0, 0, 0, 8, 0, 0, 0, 0, 7, 2, 0, 0, 0, 8, 2, 0, 0, 0, 7, 4, 0, 0, 0, 17, 4, 0, 2, 0};
        vals = {0, 0, 10, 0, 3, 4};
        r = scad::solveSketch(params, cons, vals);
        ok = r.status == 0 && std::abs(std::abs(params[5]) - 4) < 1e-6;
        std::printf("[%s] Point to line distance: y %.3f\n", ok ? "PASS" : "FAIL", params[5]);
        if (!ok) ++failures;
    }

    // ---- Project, combine, draft, press/pull, split, section ----
    {
        scad::Model shown;
        auto report = [&](bool ok, const char* name, double value, const std::string& err) {
            std::printf("[%s] %s: %.2f %s\n", ok ? "PASS" : "FAIL", name, value, err.c_str());
            if (!ok) ++failures;
        };
        auto near = [](double a, double b, double tol = 0.05) { return std::abs(a - b) < tol; };
        scad::designClear(shown);
        int id = scad::designComponents()[0].id;
        const std::vector<double> base = {1, 1, 0, 4, 0, 0, 40, 0, 40, 40, 0, 40};
        scad::designExtrude(0, base, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        const double down[3] = {0, 0, -1}, above[3] = {20, 20, 100};
        scad::SelectResult top = scad::designSelect(above, down, 0.5, 1);

        // Project the top face onto XY: 4 lines.
        std::vector<double> proj;
        std::string err = scad::designProject(id, scad::standardSketchFrame(0), top.ref, proj);
        int lines = 0;
        for (std::size_t i = 0; i < proj.size();) { if (proj[i] == 0) { ++lines; i += 5; } else break; }
        report(err.empty() && lines == 4, "Project face: lines", lines, err);

        // Press/pull the top face up 5: volume 16000 + 8000.
        err = scad::designPressPull(id, top.ref, 5, true, shown);
        double vol = scad::designComponentVolume(id);
        report(err.empty() && near(vol, 24000, 0.5), "Press/pull volume", vol, err);

        // Split at z = 7.5 (XY plane moved up): 2 bodies.
        scad::SketchFrame mid = scad::standardSketchFrame(0);
        mid.o[2] = 7.5;
        scad::Ref body; body.componentId = id; body.point[0] = 20; body.point[1] = 20; body.point[2] = 5;
        err = scad::designSplit(id, body, mid, true, shown);
        report(err.empty() && scad::designComponents()[0].bodies == 2, "Split bodies", scad::designComponents()[0].bodies, err);

        // Combine: join them back into one.
        scad::Ref upper = body; upper.point[2] = 14;
        const double lowerPoint[3] = {20, 20, 1};
        err = scad::designCombine(id, lowerPoint, {upper}, 0, false, true, shown);
        vol = scad::designComponentVolume(id);
        report(err.empty() && scad::designComponents()[0].bodies == 1 && near(vol, 24000, 0.5), "Combine join volume", vol, err);

        // Draft the 4 side walls 5 degrees about Z.
        scad::designClear(shown);
        id = scad::designComponents()[0].id;
        scad::designExtrude(0, base, 10, 0, false, false, scad::ExtrudeOperation::NewBody, true, shown);
        std::vector<scad::Ref> walls;
        const double sides[4][3] = {{20, 0, 5}, {40, 20, 5}, {20, 40, 5}, {0, 20, 5}};
        for (auto& sp : sides) { scad::Ref r; r.componentId = id; r.kind = scad::RefKind::Face; for (int k = 0; k < 3; ++k) r.point[k] = sp[k]; walls.push_back(r); }
        err = scad::designDraft(id, walls, 2, 5, true, shown);
        vol = scad::designComponentVolume(id);
        report(err.empty() && std::abs(vol - 16000) > 10, "Draft changed volume", vol, err);

        // Section at z = 4: shown top at 4.
        scad::designSetSection(true, 2, 4, false, shown);
        report(near(shown.mesh.max[2], 4, 1e-3), "Section top z", shown.mesh.max[2], "");
        scad::designSetSection(false, 2, 4, false, shown);
        report(near(shown.mesh.max[2], 10, 1e-3), "Section off top z", shown.mesh.max[2], "");
    }

    // ---- Print view and support fins ----
    {
        scad::Model shown, over, sup;
        scad::designClear(shown);
        // A "T" in the front plane: stem 10 wide (z 0..20), top bar 40 wide (z 20..30), 20 deep.
        const std::vector<double> tee = {1, 1, 0, 8, -5, 0, 5, 0, 5, 20, 20, 20, 20, 30, -20, 30, -20, 20, -5, 20};
        scad::designExtrude(1, tee, 20, 0, true, false, scad::ExtrudeOperation::NewBody, true, shown);
        const double identity[9] = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        scad::PrintInfo info;
        scad::designPrintView(true, identity, 45, shown, over, info);
        bool ok = info.overhangFaces == 2 && std::abs(info.height - 30) < 1e-6 && !over.mesh.indices.empty();
        std::printf("[%s] Print view: %d overhangs, height %.1f\n", ok ? "PASS" : "FAIL", info.overhangFaces, info.height);
        if (!ok) ++failures;
        scad::SupportSettings ss;
        std::string err = scad::designPrintSupports(ss, sup);
        ok = err.empty() && !sup.mesh.indices.empty() && sup.mesh.max[2] <= 20.0001 && sup.mesh.min[2] >= -1e-6 &&
             sup.mesh.max[0] <= 22.5 && sup.mesh.min[0] >= -22.5;
        std::printf("[%s] Support fins: z %.2f..%.2f, x %.2f..%.2f %s\n", ok ? "PASS" : "FAIL", sup.mesh.min[2], sup.mesh.max[2],
                    sup.mesh.min[0], sup.mesh.max[0], err.c_str());
        if (!ok) ++failures;
        // Triangle fins hang from the stem: they don't reach the bed (T is 20 high, arms 15 long at 45 deg).
        scad::SupportSettings tri;
        tri.shape = 1;
        err = scad::designPrintSupports(tri, sup);
        ok = err.empty() && !sup.mesh.indices.empty() && sup.mesh.min[2] > 1.0;
        std::printf("[%s] Triangle fins: lowest z %.2f %s\n", ok ? "PASS" : "FAIL", sup.mesh.min[2], err.c_str());
        if (!ok) ++failures;
        // Fixed 2 teeth per fin, thin teeth.
        scad::SupportSettings few;
        few.teethPerFin = 2; few.toothThickness = 0.4;
        err = scad::designPrintSupports(few, sup);
        ok = err.empty() && !sup.mesh.indices.empty();
        std::printf("[%s] Two teeth per fin %s\n", ok ? "PASS" : "FAIL", err.c_str());
        if (!ok) ++failures;
        // Lying on its side (turned 90 degrees about X): different overhangs.
        const double side[9] = {1, 0, 0, 0, 0, -1, 0, 1, 0};
        scad::designPrintView(true, side, 45, shown, over, info);
        ok = std::abs(info.height - 20) < 1e-6;
        std::printf("[%s] Turned on its side: height %.1f, %d overhangs\n", ok ? "PASS" : "FAIL", info.height, info.overhangFaces);
        if (!ok) ++failures;
        scad::designPrintView(false, identity, 45, shown, over, info);
        ok = std::abs(shown.mesh.max[2] - 30) < 1e-6;
        std::printf("[%s] Back to design view\n", ok ? "PASS" : "FAIL");
        if (!ok) ++failures;
    }
    return failures == 0 ? 0 : 1;
}
