# Stylus CAD – Phase 1

A stylus-first parametric CAD app for Android.

**Current build:** Phase 1 (native pipeline) plus a first look at Phases 2–3:
the app opens on the dark/light CAD interface with a test bracket in 3D.
Orbit with one finger (no end stops), pan and zoom with two, double-tap to
fit. Axis navigator (tap an axis end to look along it, drag to orbit) and a
Views menu (named views, home, 90° turns), ground grid with X/Y/Z axes. The menu
(≡) opens STEP/STL files, switches back to the test bracket and runs the
engine check, and starts a new empty design.

Sketching: **Sketch** in the top bar, pick XY / XZ / YZ. Draw lines,
rectangles and circles with the pen (or one finger with Finger draw on).
Points snap to existing points and to a zoom-dependent grid; lines lock
horizontal/vertical within 3°. Each new shape shows dimension boxes: tap one,
type a value, Done. PlaneGCS solves the sketch; fully constrained geometry
turns green. Undo/Redo work inside a sketch.

Extrude (Solid drawer): New body / Join / Cut, one side or symmetric,
flip, distance and start offset on the keypad, live preview (cut tool shown
see-through orange). Export from the menu: STL (binary), 3MF (welded,
watertight mesh per body, mm), OBJ (one object per body, mm) and STEP
(AP214, mm).

New design… asks for Part (one component, any number of bodies) or
Assembly (components positioned together; being built step by step).

Projects (.stcad): Save project / Save project as… / Open…. A zip with
project.json (design type, components, sketches, timeline) and one exact
.brep geometry file per component.

Components: the browser (top left) lists components with their bodies and
sketches. Tap one to make it active - new sketches and extrudes go into
it. Hide/show, rename, delete. Assemblies add components with
"+ New component"; a part has one. Undo covers add/delete.

Move (Solid drawer): moves the active component by X/Y/Z mm and rotates it
about a world axis through its centre, previewed as you type. Its sketches
and later extrudes follow it. Placements are saved in project files.

Insert component… (Assembly designs): brings another .stcad project (its
visible bodies, where they were placed) or a STEP file in as one new
component at the origin. Position it with Move.

Joint (Solid drawer, 2+ components with bodies): tap a spot on the part
that moves, then where it goes (face centre, hole/pin axis, edge middle,
circle centre or corner). Rigid (offset), Hinge (angle) or Slider
(distance); Facing or Same way. Joints are listed in the browser - tap one
to change its value. Check fit lists overlapping components and the
shared volume. Joints are saved in projects.

Filament materials live in `app/src/main/materials/` and are compiled to
`app/src/main/assets/materials/` with `scripts/compile_materials.sh`.

## What's in the project

```
core/            Portable C++20 modelling engine (no Android code allowed here)
  include/scad/  Public header
  src/           OCCT and PlaneGCS code
  tests/         Desktop test runner
solver/          Builds PlaneGCS as its own shared library (LGPL)
app/             Android app (Kotlin + Jetpack Compose)
  src/main/cpp/  JNI bridge between Kotlin and core/
scripts/         Download and build scripts for the dependencies
third_party/     Filled by the scripts, not committed
```

## Step 1 – Install the tools

1. Install **Android Studio** (latest stable).
2. Open **Settings > Languages & Frameworks > Android SDK > SDK Tools**, tick
   **Show Package Details**, and install:
   - NDK (Side by side) **28.2.13676358**
   - CMake **3.22.1** (or newer)
3. Install **Git**. On Windows, use **Git Bash** to run the scripts below
   (it comes with Git for Windows).
4. Set `ANDROID_HOME` to your SDK folder (shown at the top of the SDK
   settings page). In Git Bash, for example:
   ```bash
   export ANDROID_HOME="/c/Users/<you>/AppData/Local/Android/Sdk"
   ```

## Step 2 – Download and build the dependencies

From the project folder:

```bash
bash scripts/fetch_deps.sh          # downloads OCCT, PlaneGCS, Eigen, Boost, lib3mf
bash scripts/build_occt_android.sh  # 20-60 min the first time
```

The second script ends with a list of the OCCT toolkits it built.

## Step 3 – Run the app

1. Open the project folder in Android Studio and let Gradle sync.
2. Plug in a tablet or phone with **USB debugging** on.
3. Press **Run**. The self-test screen should show **PASS** on all four checks:

| Check | Proves |
| --- | --- |
| Solid modelling (OCCT) | A 30×20×10 mm block with a 10 mm hole has the right volume (5214.60 mm³) |
| Meshing (OCCT) | The part turns into triangles for the viewport (7 faces) |
| Sketch solver (PlaneGCS) | A tiny sketch solves: point B lands 50 mm from A |
| Renderer (Filament) | The 3D engine starts and reports its backend |

## Step 4 – Check 16 KB page alignment

Google Play requires native libraries that work on 16 KB-page devices.

```bash
bash scripts/check_16kb.sh app/build/outputs/apk/debug/app-debug.apk
```

Every line should say **OK**.

## Desktop tests (optional, Linux / macOS / WSL)

```bash
bash scripts/run_core_tests.sh
```

Builds OCCT for your computer once, then runs the same checks without a
device. Every new modelling feature should add a check to
`core/tests/core_tests.cpp`.

## If something fails

- **OCCT configure stops on a missing toolkit or FreeType:** some data-exchange
  toolkits depend on others. Add the module it names, or set `USE_FREETYPE=ON`
  in `scripts/build_occt_android.sh`, and run it again.
- **PlaneGCS stops on a missing FreeCAD header:** add a small stand-in file
  with that path under `solver/shim/` (see the two already there). To build
  without the solver for now, change `-DSCAD_WITH_PLANEGCS=ON` to `OFF` in
  `app/build.gradle.kts`.
- **App starts but "Load native core" fails:** the message names the missing
  `.so` file. Check it exists in `third_party/install/occt-android/lib`.

## Licences

The app is closed-source-compatible: OCCT and PlaneGCS are linked as
separate shared libraries (`libTK*.so`, `libplanegcs.so`) as the LGPL
requires. See `third_party/README.md` for every licence. The Open Source
Licenses screen comes in Phase 8.
