# PlaneGCS (FreeCAD's sketch constraint solver, LGPL-2.1) as its own
# shared library, so it can be replaced by users as the LGPL requires.
set(FREECAD_SRC  "${CMAKE_CURRENT_LIST_DIR}/../third_party/freecad/src")
set(PLANEGCS_DIR "${FREECAD_SRC}/Mod/Sketcher/App/planegcs")
set(EIGEN_DIR    "${CMAKE_CURRENT_LIST_DIR}/../third_party/eigen")
set(BOOST_DIR    "${CMAKE_CURRENT_LIST_DIR}/../third_party/boost")

foreach(dir IN ITEMS PLANEGCS_DIR EIGEN_DIR BOOST_DIR)
  if(NOT EXISTS "${${dir}}")
    message(FATAL_ERROR "${dir} missing (${${dir}}). Run scripts/fetch_deps.sh first.")
  endif()
endforeach()

# PlaneGCS includes "../../SketcherGlobal.h" by relative path, so the
# stand-in has to sit in FreeCAD's folder layout.
file(COPY "${CMAKE_CURRENT_LIST_DIR}/shim/Mod/Sketcher/SketcherGlobal.h"
     DESTINATION "${FREECAD_SRC}/Mod/Sketcher")

file(GLOB PLANEGCS_SOURCES "${PLANEGCS_DIR}/*.cpp")

add_library(planegcs SHARED ${PLANEGCS_SOURCES})
target_include_directories(planegcs
  PUBLIC  ${PLANEGCS_DIR} ${FREECAD_SRC} ${EIGEN_DIR} ${BOOST_DIR}
  # Stand-ins for FreeCAD headers (FCConfig.h, Base/Console.h).
  PRIVATE ${CMAKE_CURRENT_LIST_DIR}/shim
)
target_compile_definitions(planegcs PRIVATE _USE_MATH_DEFINES)
if(ANDROID)
  target_link_options(planegcs PRIVATE "-Wl,-z,max-page-size=16384")
endif()
