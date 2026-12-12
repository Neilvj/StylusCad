# Portable modelling core. Built two ways:
#   - for Android, pulled in by app/src/main/cpp/CMakeLists.txt
#   - for the desktop, to run core_tests (see README, "Desktop tests")
cmake_minimum_required(VERSION 3.22)
project(scad_core LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

option(SCAD_WITH_PLANEGCS "Build the PlaneGCS sketch solver" ON)
option(SCAD_BUILD_TESTS "Build the desktop test runner" OFF)
set(SCAD_OCCT_DIR "" CACHE PATH "Install prefix of an Open CASCADE build")

if(NOT EXISTS "${SCAD_OCCT_DIR}/include/opencascade/Standard_Version.hxx")
  message(FATAL_ERROR
    "Open CASCADE not found in '${SCAD_OCCT_DIR}'.\n"
    "Run scripts/fetch_deps.sh, then scripts/build_occt_android.sh (or build_occt_host.sh for desktop tests).")
endif()

# Import every OCCT toolkit that was built, so each one is linked and
# packaged into the APK (a missing dependency would crash at start-up).
file(GLOB SCAD_OCCT_SO "${SCAD_OCCT_DIR}/lib/libTK*.so")
set(SCAD_OCCT_TARGETS "")
foreach(so IN LISTS SCAD_OCCT_SO)
  get_filename_component(name "${so}" NAME_WE)
  string(REGEX REPLACE "^lib" "" name "${name}")
  if(NOT TARGET occt::${name})
    add_library(occt::${name} SHARED IMPORTED GLOBAL)
    set_target_properties(occt::${name} PROPERTIES IMPORTED_LOCATION "${so}")
  endif()
  list(APPEND SCAD_OCCT_TARGETS occt::${name})
endforeach()

add_library(scad_core STATIC
  src/core.cpp
  src/sketch_solver.cpp
  src/sketch_solve.cpp
  src/tessellate.cpp
  src/model_io.cpp
  src/design.cpp
  src/export.cpp
  src/joints.cpp
  src/features.cpp
  src/print.cpp
)
set_target_properties(scad_core PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(scad_core
  PUBLIC  ${CMAKE_CURRENT_LIST_DIR}/include
  PRIVATE ${SCAD_OCCT_DIR}/include/opencascade
)
target_link_libraries(scad_core PUBLIC ${SCAD_OCCT_TARGETS})

if(SCAD_WITH_PLANEGCS)
  add_subdirectory(${CMAKE_CURRENT_LIST_DIR}/../solver ${CMAKE_CURRENT_BINARY_DIR}/solver)
  target_link_libraries(scad_core PUBLIC planegcs)
  target_compile_definitions(scad_core PRIVATE SCAD_WITH_PLANEGCS=1)
else()
  target_compile_definitions(scad_core PRIVATE SCAD_WITH_PLANEGCS=0)
endif()

if(SCAD_BUILD_TESTS)
  add_executable(core_tests tests/core_tests.cpp)
  target_link_libraries(core_tests PRIVATE scad_core)
  # The tests also reach into the design state (e.g. to load a mesh), which uses OCCT types.
  target_include_directories(core_tests PRIVATE ${SCAD_OCCT_DIR}/include/opencascade)
  set_target_properties(core_tests PROPERTIES BUILD_RPATH "${SCAD_OCCT_DIR}/lib")
endif()
