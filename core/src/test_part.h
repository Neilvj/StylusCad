// Internal to core/: the sample part used by checks and the first viewport.
#pragma once

#include <TopoDS_Shape.hxx>

namespace scad::detail {

// 30 x 20 x 10 mm block with a 10 mm hole through its middle.
TopoDS_Shape makeTestPart();

}  // namespace scad::detail
