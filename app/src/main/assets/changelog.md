# Stylus CAD patch notes

## 12 Dec 2026 — Settings fix
- Fixed: changing Text size closed Settings, and Settings then wouldn't open again until the app was restarted. Settings now stays open and shows the new size straight away.

## 12 Dec 2026 — Bigger text
- New: Text size in Settings (Small, Normal, Large, Extra large). It works on top of your phone's own font size, so you can make Stylus CAD bigger without changing other apps.
- Fixed: with large text, the tool drawer, tool panels, sketch options and Parameters now grow to fit their labels (up to the screen width) instead of cutting them off. Buttons get taller when their text wraps.

## 12 Dec 2026 — Code health
- Changed: error messages from the geometry engine now come from the app's text file like all other text, so every message the app shows can be reworded or translated in one place.
- Changed: the main screen's code is split into clear parts (files, timeline, tools, print, and the screen itself) instead of one very long block. Nothing should look or work differently; this makes later fixes safer and quicker.

## 12 Dec 2026 — Files: DXF, opening from file managers, STL units
- New: DXF import. Open a .dxf and its lines, arcs, circles, polylines (with curved segments) and splines go into the open sketch, or a new sketch on XY. Inch, cm and metre drawings are converted to mm.
- New: DXF export (Export → DXF) of the open sketch, or the newest visible one, in mm. Helper lines go on a CONSTRUCTION layer.
- New: open projects, STEP, STL and DXF straight from a file manager ("Open with Stylus CAD").
- New: STL and OBJ exports name their unit in the file, and the Export window says which unit the numbers are in. Choose inches if you need them (slicers expect mm).

## 12 Dec 2026 — Print suggestion and clearer errors
- New: Print → Suggest turns the part the way that needs the least support (then the most bed contact, then the lowest height). It tries each side and each big flat face down.
- Changed: when constraints fight in a sketch, the message names them (e.g. "That conflicts with: Horizontal, Distance 20 mm") and says how to fix it.
- Changed: engine failures are explained in plain words (too thin, only touching at an edge, a picked edge no longer there…) with what to try; the technical cause is kept in brackets for the error log.
- Changed: failed joins and cuts say why they usually fail and suggest overlapping by about 0.1 mm.
- Fixed: the fin settings' default values had been moved into the text file by mistake; they're values again.
- Behind the scenes: the main screen's code is split into smaller files (top bar, toolbox, timeline, dialogs, theme), so changes are safer.

## 12 Dec 2026 — Text moved out of the code
- Changed: all text shown in the app (messages, hints, buttons, dialogs, help, tool tips, step names) now lives in one file, res/values/strings.xml, instead of in the code. The app looks the same; this makes a translation possible later without touching the code.

## 12 Dec 2026 — Interface
- New: Help (≡ → Help): getting started, moving around, sketching, dimensions, solids, timeline, print, files and shortcuts, plus every tool's tip. Searchable.
- New: Recent files at the top of the ≡ menu (last opened or saved).
- New: keyboard shortcuts: Ctrl+Z, Ctrl+S, Ctrl+Shift+S, Ctrl+O, Ctrl+E, Ctrl+N, Esc, Delete, F (fit), ? / F1 (help); in sketches L, A, C, R, G, B, S, D, T, O, K pick tools.
- New: mouse support: left button draws or taps, right button turns the view, middle button pans, the wheel zooms.
- Changed: undo works while a tool panel is open: the first undo cancels the open tool, the next undoes the last step.
- Changed: on phones the toolbox is narrower, with symbols on its side tabs.
- Changed: larger tap targets for tool rows, option chips and the toolbox handle; screen readers get names for the 3D view, toolbox and tabs.

## 12 Dec 2026 — 3D modelling
- New: Sweep. Tap a profile sketch (closed shape), then a line, arc or spline in another sketch as the path. New body, join or cut.
- New: Loft. Tap two or more sketches on separate planes, in order; a smooth solid passes through each shape. New body, join or cut.
- New: Mirror a body through XY, XZ, YZ or one of your planes, as a new body or joined on.
- New: opened STL meshes can be made into editable solids (offered after opening; up to 40,000 triangles). Flat areas become whole faces.
- Fixed: when a fillet or chamfer fails, the message now says the largest size that works, or which edges can't be done and what to try.
- Fixed: fillets and chamfers that came out broken (invalid) are no longer accepted.

## 12 Dec 2026 — Splines and rounded corners
- New: Trim works on splines. The piece between crossings is cut away; the rest keeps its shape through its remaining points.
- New: Offset works on splines and shapes that include them, open or closed.
- New: the sketch Fillet tool rounds corners between a line and an arc, not just two lines.
- Fixed: offset with "Same corners" now keeps rounded corners between a line and an arc at their radius too.

## 12 Dec 2026 — Patch notes and build numbers
- New: patch notes. After an update the app shows what's new once; all notes are under ≡ → What's new.
- New: every build has its own number (≡ → What's new and the error log show it), so builds can be told apart.

## 12 Dec 2026 — Sketching
- New: Spline tool. Draw a curve in one stroke; a smooth curve is fitted through it. Drag its points to reshape. End on the start to close it. Extrudes as a true curve (smooth in STEP).
- New: Polygon tool, 3–12 sides, centre to corner. Sides stay equal; sized by its diameter.
- New snaps: crossings (X), tangent to circles and arcs while drawing a line, perpendicular onto a line (⊥), and along a line's extension past its end (◇).
- New: loose ends that keep a shape from closing are marked with a red ring.
- New dimensions: angle between two lines, and point to line distance.
- Fixed: offset no longer fails when a short edge would disappear; it's left out and its neighbours are joined.

## 11 Dec 2026 — Stability
- Fixed: the engine could crash if autosave, a preview and a tool ran at the same moment.
- Fixed: undo could restore the wrong state; it now goes back exactly. Renaming a step can be undone.
- Fixed: copies of imported geometry piled up in the app's storage; unused ones are now removed.
- Fixed: changing units, grid, parameters or print settings didn't count as an unsaved change.
- Fixed: a failed save or export left an empty file behind.
- New: automatic tests for values, closed shapes and offset run on every build.

## 11 Dec 2026 — Dimensions, saving and settings
- New: horizontal and vertical distance between two points, lines or circles.
- New: dimensions drawn drafting-style, with extension lines, arrows, and diameter and radius leaders. Drag the value to move them.
- New: Export… and Save as… in one window: format, name and place.
- New: Settings for autosave (off or 1–10 min), save location (Downloads/Stylus CAD by default, any folder or SD card), theme, units (mm, cm, inch) and the pen side button.
- New: pen side button undoes. A "•" by the design name shows unsaved changes. Timeline steps can be renamed; deleting asks first.
- New: autosave with restore after a crash; "Save changes?" before New or Open; tools remember their last values; double-tap a line to dimension it; a short vibration on snap; middle and centre snapping.
- New: error log (≡ → Error log…) with crash reports to copy or share.
- Fixed: offset keeps rounded corners at their radius (or follows the offset, your choice) and no longer stops past the corner radius.
- Fixed: Project could break the sketch it was used in; projected edges into an old sketch come in as helper lines.
- Fixed: settings text was hard to read; dialogs follow the app theme.
- Changed: one toolbox with Sketch, Solid and Print tabs down its side.
