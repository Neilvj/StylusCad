// JNI bridge: the only place where Kotlin and the C++ core meet.
// Keep it thin - convert types, call the core, return.
#include <jni.h>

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

// Meshed once, then handed to Kotlin in three calls.
const scad::Mesh& testPartMesh() {
    static const scad::Mesh mesh = scad::tessellateTestPart();
    return mesh;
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

JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_testPartVertices(JNIEnv* env, jobject /*thiz*/) {
    const auto& v = testPartMesh().vertices;
    jfloatArray out = env->NewFloatArray(jsize(v.size()));
    env->SetFloatArrayRegion(out, 0, jsize(v.size()), v.data());
    return out;
}

JNIEXPORT jintArray JNICALL
Java_app_styluscad_NativeCore_testPartIndices(JNIEnv* env, jobject /*thiz*/) {
    const auto& i = testPartMesh().indices;
    jintArray out = env->NewIntArray(jsize(i.size()));
    env->SetIntArrayRegion(out, 0, jsize(i.size()), reinterpret_cast<const jint*>(i.data()));
    return out;
}

// min x, y, z then max x, y, z (mm)
JNIEXPORT jfloatArray JNICALL
Java_app_styluscad_NativeCore_testPartBounds(JNIEnv* env, jobject /*thiz*/) {
    const auto& m = testPartMesh();
    const float b[6] = {m.min[0], m.min[1], m.min[2], m.max[0], m.max[1], m.max[2]};
    jfloatArray out = env->NewFloatArray(6);
    env->SetFloatArrayRegion(out, 0, 6, b);
    return out;
}

}  // extern "C"
