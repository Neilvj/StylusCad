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

}  // extern "C"
