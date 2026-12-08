// JNI bridge: the only place where Kotlin and the C++ core meet.
// Keep it thin - convert types, call the core, return.
#include <jni.h>

#include <cstdio>
#include <mutex>
#include <vector>
#include <string>

#include "scad/core.h"

namespace {

jstring toJava(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

// "PASS: message" or "FAIL: message" - parsed in NativeCore.kt.
jstring toJava(JNIEnv* env, const scad::CheckResult& r) {
    return toJava(env, std::string(r.ok ? "PASS: " : "FAIL: ") + r.message);
}

// The model on screen. Loaded on a worker thread, then read by Kotlin
// in a few calls, so access is guarded.
std::mutex gModelMutex;
scad::Model gModel;

jfloatArray toJava(JNIEnv* env, const std::vector<float>& v) {
    jfloatArray out = env->NewFloatArray(jsize(v.size()));
    env->SetFloatArrayRegion(out, 0, jsize(v.size()), v.data());
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_occtVersion(JNIEnv* env, jobject /*thiz*/) {
    return toJava(env, scad::occtVersion());
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_checkSolidModelling(JNIEnv* env, jobject /*thiz*/) {
    return toJava(env, scad::checkSolidModelling());
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_checkMeshing(JNIEnv* env, jobject /*thiz*/) {
    return toJava(env, scad::checkMeshing());
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_checkSketchSolver(JNIEnv* env, jobject /*thiz*/) {
    return toJava(env, scad::checkSketchSolver());
}

static void show(scad::Model&& model) {
    std::lock_guard lock(gModelMutex);
    gModel = std::move(model);
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_loadTestPart(JNIEnv* /*env*/, jobject /*thiz*/) {
    scad::Model model;
    scad::designLoadTestPart(model);
    show(std::move(model));
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_newDesign(JNIEnv* /*env*/, jobject /*thiz*/) {
    scad::Model model;
    scad::designClear(model);
    show(std::move(model));
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_showCommittedDesign(JNIEnv* /*env*/, jobject /*thiz*/) {
    scad::Model model;
    scad::designCurrent(model);
    show(std::move(model));
}

JNIEXPORT jboolean JNICALL
Java_app_styluscad_NativeCore_undoDesign(JNIEnv* /*env*/, jobject /*thiz*/) {
    scad::Model model;
    if (!scad::designUndo(model)) return JNI_FALSE;
    show(std::move(model));
    return JNI_TRUE;
}

// Returns "" on success (the result is then the model on screen), or an error.
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_extrude(JNIEnv* env, jobject /*thiz*/, jint plane, jdoubleArray jprofile,
                                      jdouble distance, jdouble startOffset, jboolean symmetric, jboolean flip, jint operation,
                                      jboolean commit) {
    std::vector<double> profile(std::size_t(env->GetArrayLength(jprofile)));
    env->GetDoubleArrayRegion(jprofile, 0, jsize(profile.size()), profile.data());
    scad::Model model;
    const std::string error = scad::designExtrude(plane, profile, distance, startOffset, symmetric, flip,
                                                  scad::ExtrudeOperation(operation), commit, model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

// Returns "" on success, otherwise an error message for the user.
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_loadModelFile(JNIEnv* env, jobject /*thiz*/, jstring jpath) {
    const char* chars = env->GetStringUTFChars(jpath, nullptr);
    const std::string path(chars);
    env->ReleaseStringUTFChars(jpath, chars);

    scad::Model model;
    const std::string error = scad::loadModelFile(path, model);
    if (error.empty()) {
        std::lock_guard lock(gModelMutex);
        gModel = std::move(model);
    }
    return toJava(env, error);
}

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_modelVertices(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard lock(gModelMutex);
    return toJava(env, gModel.mesh.vertices);
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_modelIndices(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard lock(gModelMutex);
    const auto& i = gModel.mesh.indices;
    jintArray out = env->NewIntArray(jsize(i.size()));
    env->SetIntArrayRegion(out, 0, jsize(i.size()), reinterpret_cast<const jint*>(i.data()));
    return out;
}

// min x, y, z then max x, y, z (mm)
JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_modelBounds(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard lock(gModelMutex);
    const auto& m = gModel.mesh;
    return toJava(env, std::vector<float>{m.min[0], m.min[1], m.min[2], m.max[0], m.max[1], m.max[2]});
}

// Line segments: x0, y0, z0, x1, y1, z1 each.
JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_modelEdges(JNIEnv* env, jobject /*thiz*/) {
    std::lock_guard lock(gModelMutex);
    return toJava(env, gModel.edges);
}

// Result layout: [status, degreesOfFreedom, nConflicting, conflicting..., params...]
JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_solveSketch(JNIEnv* env, jobject /*thiz*/, jdoubleArray jparams,
                                          jintArray jconstraints, jdoubleArray jvalues) {
    std::vector<double> params(std::size_t(env->GetArrayLength(jparams)));
    env->GetDoubleArrayRegion(jparams, 0, jsize(params.size()), params.data());
    std::vector<int> constraints(std::size_t(env->GetArrayLength(jconstraints)));
    env->GetIntArrayRegion(jconstraints, 0, jsize(constraints.size()), reinterpret_cast<jint*>(constraints.data()));
    std::vector<double> values(std::size_t(env->GetArrayLength(jvalues)));
    env->GetDoubleArrayRegion(jvalues, 0, jsize(values.size()), values.data());

    const scad::SketchResult r = scad::solveSketch(params, constraints, values);

    std::vector<double> out{double(r.status), double(r.degreesOfFreedom), double(r.conflicting.size())};
    for (int c : r.conflicting) out.push_back(double(c));
    out.insert(out.end(), params.begin(), params.end());
    jdoubleArray result = env->NewDoubleArray(jsize(out.size()));
    env->SetDoubleArrayRegion(result, 0, jsize(out.size()), out.data());
    return result;
}

// The see-through tool of the last Cut preview: 7 floats per vertex, then indices.
JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_cutToolVertices(JNIEnv* env, jobject /*thiz*/) {
    scad::Model tool;
    scad::designLastCutTool(tool);
    return toJava(env, tool.mesh.vertices);
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_cutToolIndices(JNIEnv* env, jobject /*thiz*/) {
    scad::Model tool;
    scad::designLastCutTool(tool);
    const auto& i = tool.mesh.indices;
    jintArray out = env->NewIntArray(jsize(i.size()));
    env->SetIntArrayRegion(out, 0, jsize(i.size()), reinterpret_cast<const jint*>(i.data()));
    return out;
}

static std::string fromJava(JNIEnv* env, jstring s) {
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_exportStep(JNIEnv* env, jobject /*thiz*/, jstring path) {
    return toJava(env, scad::designExportStep(fromJava(env, path)));
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_exportStl(JNIEnv* env, jobject /*thiz*/, jstring path) {
    return toJava(env, scad::designExportStl(fromJava(env, path)));
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_export3mfModel(JNIEnv* env, jobject /*thiz*/, jstring path) {
    return toJava(env, scad::designExport3mfModel(fromJava(env, path)));
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_exportObj(JNIEnv* env, jobject /*thiz*/, jstring path) {
    return toJava(env, scad::designExportObj(fromJava(env, path)));
}

JNIEXPORT jint JNICALL
Java_app_styluscad_NativeCore_bodyCount(JNIEnv* /*env*/, jobject /*thiz*/) {
    return scad::designBodyCount();
}

JNIEXPORT jboolean JNICALL
Java_app_styluscad_NativeCore_designHasShape(JNIEnv* /*env*/, jobject /*thiz*/) {
    return scad::designHasShape() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_app_styluscad_NativeCore_designIsMeshOnly(JNIEnv* /*env*/, jobject /*thiz*/) {
    return scad::designIsMeshOnly() ? JNI_TRUE : JNI_FALSE;
}

// ---- Components ----

// One line per component, tab separated: id, name, bodies, visible (0/1),
// active (0/1), then the 12 numbers of its placement (3x4 row-major).
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_components(JNIEnv* env, jobject /*thiz*/) {
    std::string out;
    char number[40];
    for (const auto& c : scad::designComponents()) {
        out += std::to_string(c.id) + "\t" + c.name + "\t" + std::to_string(c.bodies) + "\t" +
               (c.visible ? "1" : "0") + "\t" + (c.active ? "1" : "0");
        for (double v : c.placement) {
            std::snprintf(number, sizeof number, "\t%.17g", v);
            out += number;
        }
        out += "\n";
    }
    return toJava(env, out);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_moveComponent(JNIEnv* env, jobject /*thiz*/, jint id, jdouble dx, jdouble dy,
                                            jdouble dz, jint axis, jdouble angle, jboolean commit) {
    scad::Model model;
    const std::string error = scad::designMoveComponent(id, dx, dy, dz, axis, angle, commit, model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

JNIEXPORT jint JNICALL
Java_app_styluscad_NativeCore_addComponent(JNIEnv* env, jobject /*thiz*/, jstring name) {
    scad::Model model;
    const int id = scad::designAddComponent(fromJava(env, name), model);
    show(std::move(model));
    return id;
}

JNIEXPORT jboolean JNICALL
Java_app_styluscad_NativeCore_deleteComponent(JNIEnv* /*env*/, jobject /*thiz*/, jint id) {
    scad::Model model;
    if (!scad::designDeleteComponent(id, model)) return JNI_FALSE;
    show(std::move(model));
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_setActiveComponent(JNIEnv* /*env*/, jobject /*thiz*/, jint id) {
    scad::designSetActiveComponent(id);
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_setComponentVisible(JNIEnv* /*env*/, jobject /*thiz*/, jint id, jboolean visible) {
    scad::Model model;
    scad::designSetComponentVisible(id, visible, model);
    show(std::move(model));
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_renameComponent(JNIEnv* env, jobject /*thiz*/, jint id, jstring name) {
    scad::designRenameComponent(id, fromJava(env, name));
}

// ---- Project files ----

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_saveComponentBrep(JNIEnv* env, jobject /*thiz*/, jint id, jstring path) {
    return toJava(env, scad::designSaveComponentBrep(id, fromJava(env, path)));
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_loadComponents(JNIEnv* env, jobject /*thiz*/, jobjectArray names,
                                             jobjectArray paths, jbooleanArray visible, jdoubleArray placements,
                                             jint activeIndex) {
    const jsize n = env->GetArrayLength(names);
    std::vector<double> place(static_cast<std::size_t>(n) * 12);
    if (env->GetArrayLength(placements) >= n * 12) env->GetDoubleArrayRegion(placements, 0, n * 12, place.data());
    std::vector<jboolean> vis(static_cast<std::size_t>(n));
    env->GetBooleanArrayRegion(visible, 0, n, vis.data());
    std::vector<scad::ComponentFile> files;
    for (jsize i = 0; i < n; ++i) {
        auto name = static_cast<jstring>(env->GetObjectArrayElement(names, i));
        auto path = static_cast<jstring>(env->GetObjectArrayElement(paths, i));
        scad::ComponentFile file{fromJava(env, name), fromJava(env, path), vis[std::size_t(i)] != JNI_FALSE};
        for (int k = 0; k < 12; ++k) file.placement[k] = place[std::size_t(i) * 12 + std::size_t(k)];
        files.push_back(file);
        env->DeleteLocalRef(name);
        env->DeleteLocalRef(path);
    }
    scad::Model model;
    const std::string error = scad::designLoadComponents(files, activeIndex, model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_insertBrepComponent(JNIEnv* env, jobject /*thiz*/, jstring name, jobjectArray paths,
                                                  jdoubleArray placements) {
    std::vector<std::string> files;
    const jsize n = env->GetArrayLength(paths);
    for (jsize i = 0; i < n; ++i) {
        auto path = static_cast<jstring>(env->GetObjectArrayElement(paths, i));
        files.push_back(fromJava(env, path));
        env->DeleteLocalRef(path);
    }
    std::vector<double> place(static_cast<std::size_t>(env->GetArrayLength(placements)));
    env->GetDoubleArrayRegion(placements, 0, jsize(place.size()), place.data());
    scad::Model model;
    const std::string error = scad::designInsertBrepComponent(fromJava(env, name), files, place, model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_insertStepComponent(JNIEnv* env, jobject /*thiz*/, jstring path, jstring name) {
    scad::Model model;
    const std::string error = scad::designInsertStepComponent(fromJava(env, path), fromJava(env, name), model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

// [found 0/1, componentId, kind, world origin xyz + axis xyz, local origin xyz + axis xyz]
JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_pick(JNIEnv* env, jobject /*thiz*/, jdoubleArray jorigin, jdoubleArray jdir,
                                   jdouble tolerance) {
    double origin[3], dir[3];
    env->GetDoubleArrayRegion(jorigin, 0, 3, origin);
    env->GetDoubleArrayRegion(jdir, 0, 3, dir);
    const scad::PickResult r = scad::designPick(origin, dir, tolerance);
    std::vector<double> out{r.found ? 1.0 : 0.0, double(r.componentId), double(int(r.kind))};
    out.insert(out.end(), r.world, r.world + 6);
    out.insert(out.end(), r.local, r.local + 6);
    jdoubleArray result = env->NewDoubleArray(jsize(out.size()));
    env->SetDoubleArrayRegion(result, 0, jsize(out.size()), out.data());
    return result;
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_joint(JNIEnv* env, jobject /*thiz*/, jint movingId, jdoubleArray jmoving, jint fixedId,
                                    jdoubleArray jfixed, jint type, jboolean flip, jdouble value, jboolean commit) {
    double moving[6], fixed[6];
    env->GetDoubleArrayRegion(jmoving, 0, 6, moving);
    env->GetDoubleArrayRegion(jfixed, 0, 6, fixed);
    scad::Model model;
    const std::string error = scad::designJoint(movingId, moving, fixedId, fixed, scad::JointType(type), flip, value,
                                                commit, model);
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

// One line per overlap: name A, name B, volume mm3 (tab separated).
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_checkFit(JNIEnv* env, jobject /*thiz*/) {
    std::string out;
    char number[40];
    for (const auto& o : scad::designCheckFit()) {
        std::snprintf(number, sizeof number, "%.3f", o.volume);
        out += o.a + "\t" + o.b + "\t" + number + "\n";
    }
    return toJava(env, out);
}

}  // extern "C"
