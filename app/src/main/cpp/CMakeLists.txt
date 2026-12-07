# Android native build: the JNI bridge plus the portable core.
cmake_minimum_required(VERSION 3.22.1)
project(scadjni LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(SCAD_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../..")
set(SCAD_OCCT_DIR "${SCAD_ROOT}/third_party/install/occt-android" CACHE PATH "OCCT for Android")

add_subdirectory(${SCAD_ROOT}/core ${CMAKE_CURRENT_BINARY_DIR}/core)

add_library(scadjni SHARED jni_bridge.cpp)
target_link_libraries(scadjni PRIVATE scad_core log)
# 16 KB page size support (required on Google Play for Android 15+ devices).
target_link_options(scadjni PRIVATE "-Wl,-z,max-page-size=16384")
