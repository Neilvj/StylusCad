// JNI bridge: the only place where Kotlin and the C++ core meet.
// Keep it thin - convert types, call the core, return.
#include <jni.h>

#include <cstdio>
#include <csignal>
#include <cstring>
#include <fcntl.h>
#include <unistd.h>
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

// ---- Crash marker for the app's error log ----
// On a fatal signal, write one line to a file the Kotlin side reads on the
// next start, then hand the signal on (Android still makes its own report).
char gCrashPath[512] = {0};
struct sigaction gOldActions[32];
const int kSignals[] = {SIGSEGV, SIGABRT, SIGBUS, SIGFPE, SIGILL};

void onFatalSignal(int sig, siginfo_t* info, void* ctx) {
    if (gCrashPath[0]) {
        const int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
        if (fd >= 0) {
            const char* name = sig == SIGSEGV ? "SIGSEGV (bad memory access)" : sig == SIGABRT ? "SIGABRT (aborted)"
                : sig == SIGBUS ? "SIGBUS (bus error)" : sig == SIGFPE ? "SIGFPE (arithmetic error)" : "SIGILL (illegal instruction)";
            write(fd, name, strlen(name));
            write(fd, "\n", 1);
            close(fd);
        }
    }
    // Hand on to whatever was there before.
    sigaction(sig, &gOldActions[sig], nullptr);
    if (gOldActions[sig].sa_flags & SA_SIGINFO) {
        if (gOldActions[sig].sa_sigaction) { gOldActions[sig].sa_sigaction(sig, info, ctx); return; }
    } else if (gOldActions[sig].sa_handler != SIG_DFL && gOldActions[sig].sa_handler != SIG_IGN && gOldActions[sig].sa_handler) {
        gOldActions[sig].sa_handler(sig); return;
    }
    raise(sig);
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_installCrashMarker(JNIEnv* env, jobject, jstring path) {
    const char* c = env->GetStringUTFChars(path, nullptr);
    std::strncpy(gCrashPath, c, sizeof(gCrashPath) - 1);
    env->ReleaseStringUTFChars(path, c);
    for (int sig : kSignals) {
        struct sigaction sa {};
        sa.sa_sigaction = onFatalSignal;
        sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
        sigemptyset(&sa.sa_mask);
        sigaction(sig, &sa, &gOldActions[sig]);
    }
}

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

JNIEXPORT jlong JNICALL
Java_app_styluscad_NativeCore_undoMark(JNIEnv*, jobject) { return jlong(scad::designUndoMark()); }

JNIEXPORT jint JNICALL
Java_app_styluscad_NativeCore_undoTo(JNIEnv*, jobject, jlong mark) {
    scad::Model model;
    const int r = scad::designUndoTo(long(mark), model);
    if (r == 1) show(std::move(model));
    return r;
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

// ---- Sketch planes, revolve, selection, measuring, features, timeline ----

static std::vector<double> doubles(JNIEnv* env, jdoubleArray a) {
    std::vector<double> v(std::size_t(env->GetArrayLength(a)));
    if (!v.empty()) env->GetDoubleArrayRegion(a, 0, jsize(v.size()), v.data());
    return v;
}

static jdoubleArray toJavaD(JNIEnv* env, const std::vector<double>& v) {
    jdoubleArray out = env->NewDoubleArray(jsize(v.size()));
    env->SetDoubleArrayRegion(out, 0, jsize(v.size()), v.data());
    return out;
}

static scad::SketchFrame frameOf(const std::vector<double>& f) {
    scad::SketchFrame frame{};
    for (int k = 0; k < 3 && f.size() >= 9; ++k) {
        frame.o[k] = f[std::size_t(k)];
        frame.u[k] = f[std::size_t(3 + k)];
        frame.v[k] = f[std::size_t(6 + k)];
    }
    return frame;
}

// Refs travel as 5 numbers each: componentId, kind, x, y, z (component coordinates).
static std::vector<scad::Ref> refsOf(const std::vector<double>& d) {
    std::vector<scad::Ref> out;
    for (std::size_t i = 0; i + 5 <= d.size(); i += 5) {
        scad::Ref r;
        r.componentId = int(d[i]);
        r.kind = scad::RefKind(int(d[i + 1]));
        r.point[0] = d[i + 2]; r.point[1] = d[i + 3]; r.point[2] = d[i + 4];
        out.push_back(r);
    }
    return out;
}

static jstring finish(JNIEnv* env, const std::string& error, scad::Model& model) {
    if (error.empty()) show(std::move(model));
    return toJava(env, error);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_extrudeOn(JNIEnv* env, jobject, jdoubleArray frame, jdoubleArray profile, jdouble distance,
                                        jdouble startOffset, jboolean symmetric, jboolean flip, jint operation, jboolean commit) {
    scad::Model model;
    const std::string error = scad::designExtrudeOn(frameOf(doubles(env, frame)), doubles(env, profile), distance, startOffset,
                                                    symmetric, flip, scad::ExtrudeOperation(operation), commit, model);
    return finish(env, error, model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_revolve(JNIEnv* env, jobject, jdoubleArray frame, jdoubleArray profile, jdoubleArray jaxis,
                                      jdouble angle, jint operation, jboolean commit) {
    const std::vector<double> axis = doubles(env, jaxis);
    if (axis.size() < 4) return toJava(env, "Pick a line for the axis.");
    scad::Model model;
    const std::string error = scad::designRevolve(frameOf(doubles(env, frame)), doubles(env, profile), axis.data(), angle,
                                                  scad::ExtrudeOperation(operation), commit, model);
    return finish(env, error, model);
}

// [found, componentId, kind, local xyz, world xyz, planar, frame (9), normal (3)]
JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_select(JNIEnv* env, jobject, jdoubleArray jorigin, jdoubleArray jdir, jdouble tolerance, jint kinds) {
    double origin[3], dir[3];
    env->GetDoubleArrayRegion(jorigin, 0, 3, origin);
    env->GetDoubleArrayRegion(jdir, 0, 3, dir);
    const scad::SelectResult r = scad::designSelect(origin, dir, tolerance, kinds);
    std::vector<double> out{r.found ? 1.0 : 0.0, double(r.ref.componentId), double(int(r.ref.kind))};
    out.insert(out.end(), r.ref.point, r.ref.point + 3);
    out.insert(out.end(), r.world, r.world + 3);
    out.push_back(r.planar ? 1.0 : 0.0);
    out.insert(out.end(), r.plane.o, r.plane.o + 3);
    out.insert(out.end(), r.plane.u, r.plane.u + 3);
    out.insert(out.end(), r.plane.v, r.plane.v + 3);
    out.insert(out.end(), r.normal, r.normal + 3);
    return toJavaD(env, out);
}

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_refOutline(JNIEnv* env, jobject, jdoubleArray ref) {
    const auto refs = refsOf(doubles(env, ref));
    if (refs.empty()) return toJava(env, std::vector<float>());
    return toJava(env, scad::designRefOutline(refs[0]));
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_measureText(JNIEnv* env, jobject, jdoubleArray refs) {
    return toJava(env, scad::designMeasure(refsOf(doubles(env, refs))).text);
}

JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_measureLine(JNIEnv* env, jobject, jdoubleArray refs) {
    const scad::Measurement m = scad::designMeasure(refsOf(doubles(env, refs)));
    std::vector<double> out{m.hasLine ? 1.0 : 0.0};
    out.insert(out.end(), m.from, m.from + 3);
    out.insert(out.end(), m.to, m.to + 3);
    return toJavaD(env, out);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_fillet(JNIEnv* env, jobject, jint id, jdoubleArray edges, jdouble radius, jboolean commit) {
    scad::Model model;
    return finish(env, scad::designFillet(id, refsOf(doubles(env, edges)), radius, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_chamfer(JNIEnv* env, jobject, jint id, jdoubleArray edges, jdouble distance, jboolean commit) {
    scad::Model model;
    return finish(env, scad::designChamfer(id, refsOf(doubles(env, edges)), distance, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_shell(JNIEnv* env, jobject, jint id, jdoubleArray faces, jdouble thickness, jboolean commit) {
    scad::Model model;
    return finish(env, scad::designShell(id, refsOf(doubles(env, faces)), thickness, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_hole(JNIEnv* env, jobject, jint id, jdoubleArray jframe, jdouble diameter, jdouble depth,
                                   jdouble cbDiameter, jdouble cbDepth, jboolean commit) {
    const std::vector<double> f = doubles(env, jframe);
    if (f.size() < 6) return toJava(env, "Tap a face for the hole.");
    scad::Model model;
    return finish(env, scad::designHole(id, f.data(), f.data() + 3, diameter, depth, cbDiameter, cbDepth, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_pattern(JNIEnv* env, jobject, jint id, jdoubleArray body, jint kind, jint axis, jint count,
                                      jdouble spacing, jboolean join, jboolean commit) {
    const auto refs = refsOf(doubles(env, body));
    if (refs.empty()) return toJava(env, "Tap the body to copy.");
    scad::Model model;
    return finish(env, scad::designPattern(id, refs[0], kind, axis, count, spacing, join, commit, model), model);
}

JNIEXPORT jdouble JNICALL
Java_app_styluscad_NativeCore_componentVolume(JNIEnv*, jobject, jint id) {
    return scad::designComponentVolume(id);
}

JNIEXPORT jint JNICALL
Java_app_styluscad_NativeCore_checkpoint(JNIEnv*, jobject) { return scad::designCheckpoint(); }

JNIEXPORT jboolean JNICALL
Java_app_styluscad_NativeCore_restoreCheckpoint(JNIEnv*, jobject, jint id) {
    scad::Model model;
    if (!scad::designRestoreCheckpoint(id, model)) return JNI_FALSE;
    show(std::move(model));
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_forgetCheckpoints(JNIEnv*, jobject) { scad::designForgetCheckpoints(); }

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_beginBatch(JNIEnv*, jobject) { scad::designBeginBatch(); }

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_endBatch(JNIEnv*, jobject) { scad::designEndBatch(); }

// ---- Project, combine, draft, press/pull, split, section, coarse mesh ----

JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_project(JNIEnv* env, jobject, jint sketchComponent, jdoubleArray frame, jdoubleArray ref) {
    const auto refs = refsOf(doubles(env, ref));
    std::vector<double> out;
    if (refs.empty()) return toJavaD(env, out);
    const std::string error = scad::designProject(sketchComponent, frameOf(doubles(env, frame)), refs[0], out);
    if (!error.empty()) out.clear();
    return toJavaD(env, out);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_combine(JNIEnv* env, jobject, jint targetId, jdoubleArray targetPoint, jdoubleArray tools,
                                      jint operation, jboolean keepTools, jboolean commit) {
    const std::vector<double> p = doubles(env, targetPoint);
    if (p.size() < 3) return toJava(env, "Tap the body to keep (the target).");
    scad::Model model;
    return finish(env, scad::designCombine(targetId, p.data(), refsOf(doubles(env, tools)), operation, keepTools, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_draft(JNIEnv* env, jobject, jint id, jdoubleArray faces, jint axis, jdouble angle, jboolean commit) {
    scad::Model model;
    return finish(env, scad::designDraft(id, refsOf(doubles(env, faces)), axis, angle, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_pressPull(JNIEnv* env, jobject, jint id, jdoubleArray face, jdouble distance, jboolean commit) {
    const auto refs = refsOf(doubles(env, face));
    if (refs.empty()) return toJava(env, "Tap a flat face.");
    scad::Model model;
    return finish(env, scad::designPressPull(id, refs[0], distance, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_split(JNIEnv* env, jobject, jint id, jdoubleArray body, jdoubleArray plane, jboolean commit) {
    const auto refs = refsOf(doubles(env, body));
    if (refs.empty()) return toJava(env, "Tap the body to split.");
    scad::Model model;
    return finish(env, scad::designSplit(id, refs[0], frameOf(doubles(env, plane)), commit, model), model);
}

// [rot 3x3, overhang mm^2 left], or empty if there's nothing to turn.
JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_printSuggest(JNIEnv* env, jobject, jdouble threshold) {
    double rot[9];
    double over = 0;
    if (!scad::designPrintSuggest(threshold, rot, over)) return toJavaD(env, {});
    std::vector<double> out(rot, rot + 9);
    out.push_back(over);
    return toJavaD(env, out);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_mirror(JNIEnv* env, jobject, jint id, jdoubleArray body, jdoubleArray plane, jboolean join, jboolean commit) {
    const auto refs = refsOf(doubles(env, body));
    if (refs.empty()) return toJava(env, "Tap the body to mirror.");
    scad::Model model;
    return finish(env, scad::designMirror(id, refs[0], frameOf(doubles(env, plane)), join, commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_sweep(JNIEnv* env, jobject, jdoubleArray frame, jdoubleArray profile, jdoubleArray pathFrame,
                                    jdoubleArray path, jint operation, jboolean commit) {
    scad::Model model;
    const std::string error = scad::designSweep(frameOf(doubles(env, frame)), doubles(env, profile), frameOf(doubles(env, pathFrame)),
                                                doubles(env, path), scad::ExtrudeOperation(operation), commit, model);
    return finish(env, error, model);
}

// frames: 9 numbers per section; profiles: one array per section.
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_loft(JNIEnv* env, jobject, jdoubleArray jframes, jobjectArray jprofiles, jint operation, jboolean commit) {
    const std::vector<double> all = doubles(env, jframes);
    std::vector<scad::SketchFrame> frames;
    std::vector<std::vector<double>> profiles;
    const jsize n = env->GetArrayLength(jprofiles);
    for (jsize k = 0; k < n && std::size_t(9 * k + 9) <= all.size(); ++k) {
        frames.push_back(frameOf(std::vector<double>(all.begin() + 9 * k, all.begin() + 9 * k + 9)));
        auto arr = static_cast<jdoubleArray>(env->GetObjectArrayElement(jprofiles, k));
        profiles.push_back(doubles(env, arr));
        env->DeleteLocalRef(arr);
    }
    scad::Model model;
    return finish(env, scad::designLoft(frames, profiles, scad::ExtrudeOperation(operation), commit, model), model);
}

JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_meshToSolid(JNIEnv* env, jobject) {
    scad::Model model;
    return finish(env, scad::designMeshToSolid(model), model);
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_setSection(JNIEnv*, jobject, jboolean on, jint axis, jdouble offset, jboolean flip) {
    scad::Model model;
    scad::designSetSection(on, axis, offset, flip, model);
    show(std::move(model));
}

static scad::Model gCoarse;

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_computeCoarse(JNIEnv*, jobject) {
    scad::Model model;
    scad::designCurrentCoarse(model);
    std::lock_guard lock(gModelMutex);
    gCoarse = std::move(model);
}

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_coarseVertices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    return toJava(env, gCoarse.mesh.vertices);
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_coarseIndices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    jintArray out = env->NewIntArray(jsize(gCoarse.mesh.indices.size()));
    env->SetIntArrayRegion(out, 0, jsize(gCoarse.mesh.indices.size()), reinterpret_cast<const jint*>(gCoarse.mesh.indices.data()));
    return out;
}

// ---- Print view ----

static scad::Model gOverhangs, gSupports;

static jintArray indicesOf(JNIEnv* env, const scad::Model& m) {
    jintArray out = env->NewIntArray(jsize(m.mesh.indices.size()));
    env->SetIntArrayRegion(out, 0, jsize(m.mesh.indices.size()), reinterpret_cast<const jint*>(m.mesh.indices.data()));
    return out;
}

// [height, size x, y, z, overhang faces, overhang area]
JNIEXPORT jdoubleArray JNICALL
Java_app_styluscad_NativeCore_printView(JNIEnv* env, jobject, jboolean on, jdoubleArray jrot, jdouble threshold) {
    std::vector<double> rot = doubles(env, jrot);
    if (rot.size() < 9) rot = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    scad::Model model, overhangs;
    scad::PrintInfo info;
    scad::designPrintView(on, rot.data(), threshold, model, overhangs, info);
    show(std::move(model));
    {
        std::lock_guard lock(gModelMutex);
        gOverhangs = std::move(overhangs);
        if (!on) gSupports = scad::Model();
    }
    return toJavaD(env, {info.height, info.size[0], info.size[1], info.size[2], double(info.overhangFaces), info.overhangArea});
}

// settings: thickness, gap, spacing, tooth width, tooth spacing, pad height, pad width, min area,
//           tooth thickness, teeth per fin, shape (0 wall, 1 triangle), triangle angle
JNIEXPORT jstring JNICALL
Java_app_styluscad_NativeCore_printSupports(JNIEnv* env, jobject, jdoubleArray jsettings, jdoubleArray only) {
    const std::vector<double> v = doubles(env, jsettings);
    scad::SupportSettings ss;
    if (v.size() >= 8) {
        ss.thickness = v[0]; ss.gap = v[1]; ss.spacing = v[2]; ss.toothWidth = v[3];
        ss.toothSpacing = v[4]; ss.padHeight = v[5]; ss.padWidth = v[6]; ss.minArea = v[7];
    }
    if (v.size() >= 12) {
        ss.toothThickness = v[8]; ss.teethPerFin = v[9]; ss.shape = int(v[10]); ss.triangleAngle = v[11];
    }
    ss.only = doubles(env, only);
    scad::Model supports;
    const std::string error = scad::designPrintSupports(ss, supports);
    if (error.empty()) {
        std::lock_guard lock(gModelMutex);
        gSupports = std::move(supports);
    }
    return toJava(env, error);
}

JNIEXPORT void JNICALL
Java_app_styluscad_NativeCore_printClearSupports(JNIEnv*, jobject) {
    scad::designPrintClearSupports();
    std::lock_guard lock(gModelMutex);
    gSupports = scad::Model();
}

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_overhangVertices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    return toJava(env, gOverhangs.mesh.vertices);
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_overhangIndices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    return indicesOf(env, gOverhangs);
}

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_supportVertices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    return toJava(env, gSupports.mesh.vertices);
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_supportIndices(JNIEnv* env, jobject) {
    std::lock_guard lock(gModelMutex);
    return indicesOf(env, gSupports);
}

}  // extern "C"
