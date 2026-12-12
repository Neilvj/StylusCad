package app.styluscad.feature

import app.styluscad.R
import app.styluscad.tx
import android.content.Context
import android.net.Uri
import app.styluscad.NativeCore
import app.styluscad.sketch.Constraint
import app.styluscad.sketch.ConstraintType
import app.styluscad.sketch.Sketch
import app.styluscad.sketch.SketchEntity
import app.styluscad.sketch.SketchPlane
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything a project file holds, apart from the solids (kept in the C++
 * core). [owners] maps each sketch to its component id.
 */
data class ProjectData(
    val name: String,
    val kind: DesignKind,
    val timeline: List<String>,
    val sketches: List<Sketch>,
    val hidden: Set<Sketch>,
    val owners: Map<Sketch, Int>,
    val sketchCount: Int,
    val extrudeCount: Int,
    val joints: List<JointRecord> = emptyList(),
    /** The timeline (version 2 files); empty for older files. */
    val features: List<Feature> = emptyList(),
    /** True when the timeline couldn't be rebuilt and the saved shapes were loaded instead. */
    val rebuildFailed: Boolean = false,
    /** Rolled back: only steps before this index are applied (-1 = all). */
    val marker: Int = -1,
    /** Print setup (orientation, fin settings). */
    val print: PrintSettings? = null,
)

/**
 * Project files (.stcad): a zip with project.json and one .brep file of
 * exact geometry per component.
 *
 *   project.json
 *   components/c1.brep, c2.brep, ...   (missing for components without bodies)
 *
 * Call from a worker thread. Save/load return "" or an error message.
 */
object ProjectFile {
    const val EXTENSION = "stcad"
    private const val FORMAT = "stylus-cad-project"
    private const val VERSION = 2

    fun save(context: Context, uri: Uri, data: ProjectData): String {
        if (NativeCore.designIsMeshOnly()) {
            return tx(R.string.stl_cant_be_saved_as_project)
        }
        val temp = ArrayList<File>()
        try {
            val components = NativeCore.componentList()
            val geometry = LinkedHashMap<String, File>() // zip entry -> file
            val list = JSONArray()
            var activeIndex = 0
            components.forEachIndexed { index, c ->
                if (c.active) activeIndex = index
                val entry = "components/c${index + 1}.brep"
                val file = File(context.cacheDir, "save_c${index + 1}.brep").also { temp += it }
                val error = NativeCore.saveComponentBrep(c.id, file.absolutePath)
                val hasGeometry = when (error) {
                    "" -> { geometry[entry] = file; true }
                    "empty" -> false
                    else -> return error
                }
                list.put(
                    JSONObject()
                        .put("id", "c${index + 1}")
                        .put("name", c.name)
                        .put("parent", JSONObject.NULL)
                        .put("transform", JSONArray(c.placement.toList() + listOf(0.0, 0.0, 0.0, 1.0)))
                        .put("visible", c.visible)
                        .put("geometry", if (hasGeometry) entry else JSONObject.NULL)
                        .put("sketches", JSONArray(if (data.features.isNotEmpty()) emptyList() else data.sketches.filter { data.owners[it] == c.id }
                            .map { sketchToJson(it, it in data.hidden) }))
                )
            }
            val json = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("name", data.name)
                .put("kind", data.kind.fileName)
                .put("timeline", JSONArray(data.timeline))
                .put("sketchCount", data.sketchCount)
                .put("extrudeCount", data.extrudeCount)
                .put("activeComponent", activeIndex)
                .put("components", list)
                .put("unit", app.styluscad.model.Design.unit.label)
                .put("gridSnap", app.styluscad.model.Design.gridSnap)
                .put("gridStep", app.styluscad.model.Design.gridStep)
                .put("parameters", JSONArray(app.styluscad.model.Design.parameters.map {
                    JSONObject().put("name", it.name).put("value", it.text).put("length", it.length).put("comment", it.comment)
                }))
                .put("sketchList", JSONArray(data.sketches.map { sk ->
                    sketchToJson(sk, sk in data.hidden).put("owner", data.owners[sk] ?: 1)
                }))
                .put("features", JSONArray(data.features.mapNotNull { f ->
                    featureToJson(f, data.sketches) { path ->
                        val entry = "timeline/g${geometry.size + 1}.brep"
                        geometry[entry] = File(path)
                        entry
                    }?.put("suppressed", f.suppressed)?.also { o -> f.customName?.let { o.put("name", it) } }
                }))
                .put("marker", data.marker)
                .put("print", data.print?.let { ps ->
                    JSONObject().put("rot", JSONArray(ps.rot.toList())).put("supports", ps.supports).put("step", ps.step).put("triangle", ps.triangle)
                        .put("values", JSONArray(ps.fields.map { it.text }))
                } ?: JSONObject.NULL)
                .put("joints", JSONArray(data.joints.mapNotNull { j ->
                    // Components are stored by position: 0, 1, 2...
                    val moving = components.indexOfFirst { it.id == j.movingId }
                    val fixed = components.indexOfFirst { it.id == j.fixedId }
                    if (moving < 0 || fixed < 0) null else JSONObject()
                        .put("type", j.kind.name)
                        .put("moving", moving)
                        .put("movingFrame", JSONArray(j.movingFrame.toList()))
                        .put("fixed", fixed)
                        .put("fixedFrame", JSONArray(j.fixedFrame.toList()))
                        .put("flip", j.flip)
                        .put("value", j.value)
                }))
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: return tx(R.string.file_cant_be_opened_for_writing)
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("project.json"))
                zip.write(json.toString(2).toByteArray())
                zip.closeEntry()
                for ((entry, file) in geometry) {
                    zip.putNextEntry(ZipEntry(entry))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            return ""
        } catch (e: Exception) {
            return e.message ?: tx(R.string.project_couldnt_be_saved)
        } finally {
            temp.forEach { it.delete() }
        }
    }

    /** Reads a project; on success the core holds its components and the data is returned. */
    fun load(context: Context, uri: Uri): Pair<String, ProjectData?> {
        val temp = ArrayList<File>()
        try {
            var json: JSONObject? = null
            val files = HashMap<String, File>() // zip entry -> extracted file
            val input = context.contentResolver.openInputStream(uri) ?: return tx(R.string.file_couldnt_be_opened) to null
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when {
                        entry.name == "project.json" -> json = JSONObject(zip.readBytes().decodeToString())
                        entry.name.startsWith("components/") && entry.name.endsWith(".brep") -> {
                            val file = File(context.cacheDir, "open_${files.size}.brep").also { temp += it }
                            file.outputStream().use { zip.copyTo(it) }
                            files[entry.name] = file
                        }
                        entry.name.startsWith("timeline/") && entry.name.endsWith(".brep") -> {
                            // Kept for later rebuilds, so not a temporary file.
                            val dir = File(context.filesDir, "timeline").apply { mkdirs() }
                            val file = File(dir, "p${System.nanoTime()}.brep")
                            file.outputStream().use { zip.copyTo(it) }
                            files[entry.name] = file
                        }
                    }
                }
            }
            val project = json ?: return tx(R.string.not_a_stylus_cad_project) to null
            if (project.optString("format") != FORMAT) return tx(R.string.not_a_stylus_cad_project) to null
            if (project.optInt("version") > VERSION) return tx(R.string.project_from_newer_version) to null

            val comps = project.getJSONArray("components")
            val names = ArrayList<String>()
            val paths = ArrayList<String>()
            val visible = ArrayList<Boolean>()
            val placements = ArrayList<Double>()
            val sketches = ArrayList<Sketch>()
            val hidden = HashSet<Sketch>()
            val owners = HashMap<Sketch, Int>()
            for (i in 0 until comps.length()) {
                val c = comps.getJSONObject(i)
                names += c.optString("name", "Component ${i + 1}")
                val geometry = if (c.isNull("geometry")) null else c.optString("geometry")
                paths += geometry?.let { files[it]?.absolutePath } ?: ""
                visible += c.optBoolean("visible", true)
                // 4x4 row-major in the file; the core takes the top 3 rows.
                val t = c.optJSONArray("transform")
                for (k in 0 until 12) placements += if (t != null && t.length() >= 12) t.getDouble(k) else NativeCore.IDENTITY[k]
                val list = c.optJSONArray("sketches") ?: JSONArray()
                for (k in 0 until list.length()) {
                    val obj = list.getJSONObject(k)
                    val sketch = sketchFromJson(obj)
                    sketches += sketch
                    owners[sketch] = i + 1 // the core numbers loaded components 1, 2, 3...
                    if (obj.optBoolean("hidden")) hidden += sketch
                }
            }
            // Units, grid and parameters first: the timeline's values use them.
            app.styluscad.model.Design.unit = app.styluscad.model.LengthUnit.entries.firstOrNull { it.label == project.optString("unit") } ?: app.styluscad.model.LengthUnit.MM
            app.styluscad.model.Design.gridSnap = project.optBoolean("gridSnap", true)
            app.styluscad.model.Design.gridStep = project.optDouble("gridStep", 0.0)
            app.styluscad.model.Design.parameters.clear()
            project.optJSONArray("parameters")?.let { list ->
                for (k in 0 until list.length()) {
                    val o = list.getJSONObject(k)
                    app.styluscad.model.Design.parameters += app.styluscad.model.Parameter(o.getString("name"), o.optString("value"),
                        o.optBoolean("length", true), o.optString("comment"))
                }
            }

            // Version 2: sketches with their owners' ids, and the timeline.
            var features = emptyList<Feature>()
            var rebuildFailed = false
            var marker = -1
            project.optJSONArray("sketchList")?.let { list ->
                for (k in 0 until list.length()) {
                    val obj = list.getJSONObject(k)
                    val sketch = sketchFromJson(obj)
                    sketches += sketch
                    owners[sketch] = obj.optInt("owner", 1)
                    if (obj.optBoolean("hidden")) hidden += sketch
                }
            }
            val featureList = project.optJSONArray("features")
            if (featureList != null && featureList.length() > 0) {
                features = (0 until featureList.length()).mapNotNull { k ->
                    val o = featureList.getJSONObject(k)
                    featureFromJson(o, sketches, files)?.also { it.suppressed = o.optBoolean("suppressed", false); it.customName = o.optString("name", "").ifEmpty { null } }
                }
                marker = project.optInt("marker", -1).takeIf { it in 0 until features.size } ?: -1
                NativeCore.beginBatch()
                features = try { Timeline.replay(features, 0, 0, if (marker >= 0) marker else features.size) } finally { NativeCore.endBatch() }
                rebuildFailed = features.any { it.error != null }
            }

            // Version 1 files from before components stored activeComponent as "root".
            val active = project.opt("activeComponent").let { if (it is Number) it.toInt() else 0 }
            if (features.isEmpty() || rebuildFailed) {
                val error = NativeCore.loadComponents(
                    names.toTypedArray(), paths.toTypedArray(), visible.toBooleanArray(), placements.toDoubleArray(), active,
                )
                if (error.isNotEmpty()) return error to null
                if (rebuildFailed) { features = features.map { it.withState(0, it.error) }; marker = -1 }
            } else {
                // Names and visibility as saved.
                val now = NativeCore.componentList()
                now.forEachIndexed { i, c ->
                    names.getOrNull(i)?.let { if (it != c.name) NativeCore.renameComponent(c.id, it) }
                    visible.getOrNull(i)?.let { if (it != c.visible) NativeCore.setComponentVisible(c.id, it) }
                }
                now.getOrNull(active)?.let { NativeCore.setActiveComponent(it.id) }
                NativeCore.showCommittedDesign()
            }

            val timeline = project.optJSONArray("timeline")?.let { t -> (0 until t.length()).map { t.getString(it) } } ?: emptyList()
            val kind = DesignKind.entries.firstOrNull { it.fileName == project.optString("kind") } ?: DesignKind.Part
            val jointList = project.optJSONArray("joints") ?: JSONArray()
            fun frame(a: JSONArray) = DoubleArray(6) { a.getDouble(it) }
            val joints = (0 until jointList.length()).mapNotNull { k ->
                val j = jointList.getJSONObject(k)
                val jointKind = JointKind.entries.firstOrNull { it.name == j.optString("type") } ?: return@mapNotNull null
                JointRecord(
                    jointKind, j.getInt("moving") + 1, frame(j.getJSONArray("movingFrame")),
                    j.getInt("fixed") + 1, frame(j.getJSONArray("fixedFrame")), j.optBoolean("flip"), j.optDouble("value", 0.0),
                )
            }
            return "" to ProjectData(
                name = project.optString("name", "Untitled"),
                kind = kind,
                timeline = timeline,
                sketches = sketches,
                hidden = hidden,
                owners = owners,
                sketchCount = project.optInt("sketchCount", sketches.size),
                extrudeCount = project.optInt("extrudeCount", 0),
                joints = joints,
                features = features,
                rebuildFailed = rebuildFailed,
                marker = marker,
                print = project.optJSONObject("print")?.let { o ->
                    val base = PrintSettings()
                    val rot = o.optJSONArray("rot")
                    val values = o.optJSONArray("values")
                    base.copy(
                        rot = if (rot != null && rot.length() == 9) DoubleArray(9) { rot.getDouble(it) } else base.rot,
                        supports = o.optBoolean("supports", false),
                        step = o.optDouble("step", 90.0),
                        triangle = o.optBoolean("triangle", false),
                        fields = base.fields.mapIndexed { i, f -> if (values != null && i < values.length()) f.copy(text = values.getString(i)) else f },
                    )
                },
            )
        } catch (e: Exception) {
            return (e.message ?: tx(R.string.project_couldnt_be_read)) to null
        } finally {
            temp.forEach { it.delete() }
        }
    }

    /**
     * Inserts another project into the current design as one new component
     * (its bodies, where they were placed; sketches are left behind).
     * Call from a worker thread. Returns "" or an error message.
     */
    fun insertAsComponent(context: Context, uri: Uri, name: String): String {
        val temp = ArrayList<File>()
        try {
            var json: JSONObject? = null
            val files = HashMap<String, File>()
            val input = context.contentResolver.openInputStream(uri) ?: return tx(R.string.file_couldnt_be_opened)
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when {
                        entry.name == "project.json" -> json = JSONObject(zip.readBytes().decodeToString())
                        entry.name.startsWith("components/") && entry.name.endsWith(".brep") -> {
                            val file = File(context.cacheDir, "insert_${files.size}.brep").also { temp += it }
                            file.outputStream().use { zip.copyTo(it) }
                            files[entry.name] = file
                        }
                    }
                }
            }
            val project = json ?: return tx(R.string.not_a_stylus_cad_project)
            if (project.optString("format") != FORMAT) return tx(R.string.not_a_stylus_cad_project)
            val comps = project.getJSONArray("components")
            val paths = ArrayList<String>()
            val placements = ArrayList<Double>()
            for (i in 0 until comps.length()) {
                val c = comps.getJSONObject(i)
                if (c.isNull("geometry") || !c.optBoolean("visible", true)) continue
                val file = files[c.optString("geometry")] ?: continue
                paths += file.absolutePath
                val t = c.optJSONArray("transform")
                for (k in 0 until 12) placements += if (t != null && t.length() >= 12) t.getDouble(k) else NativeCore.IDENTITY[k]
            }
            if (paths.isEmpty()) return tx(R.string.design_has_no_bodies_to_insert)
            return NativeCore.insertBrepComponent(name, paths.toTypedArray(), placements.toDoubleArray())
        } catch (e: Exception) {
            return e.message ?: tx(R.string.design_couldnt_be_inserted)
        } finally {
            temp.forEach { it.delete() }
        }
    }

    // ---- Sketches as JSON: points by index (0 is the fixed origin) ----

    private fun sketchToJson(s: Sketch, hidden: Boolean): JSONObject {
        val pointIndex = s.points.withIndex().associate { it.value to it.index }
        val entityIndex = s.entities.withIndex().associate { it.value to it.index }
        fun pi(p: app.styluscad.sketch.SketchPoint?) = p?.let { pointIndex.getValue(it) } ?: -1
        fun ei(e: SketchEntity?) = e?.let { entityIndex.getValue(it) } ?: -1
        val plane = SketchPlane.entries.firstOrNull { it.frame.contentEquals(s.frame) }
        return JSONObject()
            .put("plane", plane?.name ?: "FACE")
            .put("frame", JSONArray(s.frame.toList()))
            .put("label", s.label)
            .put("hidden", hidden)
            .put("points", JSONArray(s.points.map { JSONArray(listOf(it.x, it.y, it.fixed)) }))
            .put("entities", JSONArray(s.entities.map { e ->
                when (e) {
                    is SketchEntity.Line -> JSONObject().put("type", "line").put("a", pi(e.start)).put("b", pi(e.end))
                    is SketchEntity.Circle -> JSONObject().put("type", "circle").put("c", pi(e.center)).put("r", e.radius)
                    is SketchEntity.Arc -> JSONObject().put("type", "arc").put("c", pi(e.center))
                        .put("a", pi(e.start)).put("b", pi(e.end)).put("r", e.radius)
                    is SketchEntity.Spline -> JSONObject().put("type", "spline").put("p", JSONArray(e.points.map { pi(it) }))
                }.put("construction", e.construction)
            }))
            .put("constraints", JSONArray(s.constraints.map { c ->
                JSONObject()
                    .put("type", c.type.name)
                    .put("a", pi(c.a)).put("b", pi(c.b)).put("c", pi(c.c)).put("d", pi(c.d))
                    .put("circle", ei(c.circle)).put("circle2", ei(c.circle2))
                    .put("value", c.value)
                    .put("owner", ei(c.owner))
                    .put("internal", c.internal)
                    .put("labelU", c.labelU).put("labelV", c.labelV)
                    .put("expr", c.expr ?: JSONObject.NULL).put("exprHalf", c.exprHalf)
            }))
    }

    private fun sketchFromJson(obj: JSONObject): Sketch {
        val frameJson = obj.optJSONArray("frame")
        val s = if (frameJson != null && frameJson.length() == 9) {
            Sketch(DoubleArray(9) { frameJson.getDouble(it) }, obj.optString("label", "a face"))
        } else {
            Sketch(SketchPlane.valueOf(obj.getString("plane")))
        }
        val pts = obj.getJSONArray("points")
        for (i in 1 until pts.length()) { // 0 is the origin, made by Sketch itself
            val p = pts.getJSONArray(i)
            // Fixed points (projected from the model) stay fixed.
            if (p.length() > 2 && p.optBoolean(2)) s.points += app.styluscad.sketch.SketchPoint(p.getDouble(0), p.getDouble(1), fixed = true)
            else s.addPoint(p.getDouble(0), p.getDouble(1))
        }
        val ents = obj.getJSONArray("entities")
        for (i in 0 until ents.length()) {
            val e = ents.getJSONObject(i)
            s.entities += when (e.getString("type")) {
                "circle" -> SketchEntity.Circle(s.points[e.getInt("c")], e.getDouble("r"))
                "arc" -> SketchEntity.Arc(s.points[e.getInt("c")], s.points[e.getInt("a")], s.points[e.getInt("b")], e.getDouble("r"))
                "spline" -> e.getJSONArray("p").let { a -> SketchEntity.Spline((0 until a.length()).map { s.points[a.getInt(it)] }) }
                else -> SketchEntity.Line(s.points[e.getInt("a")], s.points[e.getInt("b")])
            }.also { it.construction = e.optBoolean("construction", false) }
        }
        val cons = obj.getJSONArray("constraints")
        fun pt(i: Int) = if (i >= 0) s.points[i] else null
        fun en(i: Int) = if (i >= 0) s.entities[i] else null
        for (i in 0 until cons.length()) {
            val c = cons.getJSONObject(i)
            s.constraints += Constraint(
                type = ConstraintType.valueOf(c.getString("type")),
                a = s.points[c.getInt("a")],
                b = pt(c.optInt("b", -1)),
                circle = en(c.optInt("circle", -1)),
                value = c.getDouble("value"),
                owner = en(c.optInt("owner", -1)),
                c = pt(c.optInt("c", -1)),
                d = pt(c.optInt("d", -1)),
                circle2 = en(c.optInt("circle2", -1)),
                internal = c.optBoolean("internal", false),
            ).also { k ->
                k.labelU = c.optDouble("labelU", 0.0); k.labelV = c.optDouble("labelV", 0.0)
                k.expr = if (c.isNull("expr")) null else c.optString("expr").ifEmpty { null }
                k.exprHalf = c.optBoolean("exprHalf", false)
            }
        }
        s.solve() // works out degrees of freedom again
        return s
    }

    // ---- Timeline steps as JSON ----

    private fun refsJson(refs: List<Ref>) = JSONArray(refs.map { JSONArray(it.encode().toList()) })
    private fun refsFrom(a: JSONArray?): List<Ref> = (0 until (a?.length() ?: 0)).map { i ->
        val r = a!!.getJSONArray(i)
        Ref(r.getInt(0), r.getInt(1), doubleArrayOf(r.getDouble(2), r.getDouble(3), r.getDouble(4)))
    }
    private fun doublesOf(a: JSONArray?) = DoubleArray(a?.length() ?: 0) { a!!.getDouble(it) }

    private fun featureToJson(f: Feature, sketches: List<Sketch>, keepFile: (String) -> String): JSONObject? {
        fun sk(s: Sketch) = sketches.indexOf(s)
        return when (f) {
            is TestPartFeature -> JSONObject().put("type", "testPart")
            is ImportFeature -> JSONObject().put("type", "import").put("name", f.name).put("geometry", keepFile(f.brepPath))
            is InsertFeature -> JSONObject().put("type", "insert").put("name", f.name).put("geometry", keepFile(f.brepPath))
            is AddComponentFeature -> JSONObject().put("type", "addComponent").put("name", f.name)
            is DeleteComponentFeature -> JSONObject().put("type", "deleteComponent").put("id", f.id).put("name", f.name)
            is SketchFeature -> JSONObject().put("type", "sketch").put("sketch", sk(f.sketch)).put("component", f.componentId).put("number", f.number)
            is ExtrudeFeature -> JSONObject().put("type", "extrude").put("sketch", sk(f.sketch)).put("component", f.componentId)
                .put("number", f.number).put("operation", f.settings.operation.name).put("symmetric", f.settings.symmetric)
                .put("flip", f.settings.flip).put("distance", f.settings.distanceText).put("offset", f.settings.offsetText)
            is RevolveFeature -> JSONObject().put("type", "revolve").put("sketch", sk(f.sketch)).put("component", f.componentId)
                .put("number", f.number).put("operation", f.settings.operation.name).put("axis", f.settings.axis)
                .put("line", f.settings.line?.let { JSONArray(it.toList()) } ?: JSONObject.NULL).put("angle", f.settings.angleText)
            is EdgeFeature -> JSONObject().put("type", if (f.chamfer) "chamfer" else "fillet").put("component", f.componentId)
                .put("edges", refsJson(f.edges)).put("size", f.sizeText).put("number", f.number)
            is ShellFeature -> JSONObject().put("type", "shell").put("component", f.componentId)
                .put("faces", refsJson(f.faces)).put("thickness", f.thicknessText).put("number", f.number)
            is HoleFeature -> JSONObject().put("type", "hole").put("component", f.componentId).put("frame", JSONArray(f.frame.toList()))
                .put("diameter", f.diameterText).put("depth", f.depthText).put("cbDiameter", f.counterboreDiameterText)
                .put("cbDepth", f.counterboreDepthText).put("number", f.number)
            is PatternFeature -> JSONObject().put("type", "pattern").put("component", f.componentId).put("body", refsJson(listOf(f.body)))
                .put("round", f.round).put("axis", f.axis).put("count", f.countText).put("spacing", f.spacingText)
                .put("join", f.join).put("number", f.number)
            is MoveFeature -> JSONObject().put("type", "move").put("component", f.componentId).put("name", f.name)
                .put("x", f.settings.xText).put("y", f.settings.yText).put("z", f.settings.zText)
                .put("angle", f.settings.angleText).put("axis", f.settings.axis)
            is CombineFeature -> JSONObject().put("type", "combine").put("target", f.targetId).put("targetPoint", JSONArray(f.targetPoint.toList()))
                .put("tools", refsJson(f.tools)).put("operation", f.operation).put("keepTools", f.keepTools).put("number", f.number)
            is PressPullFeature -> JSONObject().put("type", "pressPull").put("component", f.componentId).put("face", refsJson(listOf(f.face)))
                .put("distance", f.distanceText).put("number", f.number)
            is DraftFeature -> JSONObject().put("type", "draft").put("component", f.componentId).put("faces", refsJson(f.faces))
                .put("axis", f.axis).put("angle", f.angleText).put("number", f.number)
            is MirrorFeature -> JSONObject().put("type", "mirror").put("component", f.componentId).put("body", refsJson(listOf(f.body)))
                .put("base", f.base).put("offset", f.offsetText).put("frame", f.frame?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)
                .put("join", f.join).put("number", f.number)
            is SweepFeature -> JSONObject().put("type", "sweep").put("sketch", sk(f.sketch)).put("path", sk(f.path))
                .put("pathPiece", f.pathPiece).put("component", f.componentId).put("operation", f.operation.name).put("number", f.number)
            is LoftFeature -> JSONObject().put("type", "loft").put("sections", JSONArray(f.sections.map { sk(it) }))
                .put("component", f.componentId).put("operation", f.operation.name).put("number", f.number)
            is SplitFeature -> JSONObject().put("type", "split").put("component", f.componentId).put("body", refsJson(listOf(f.body)))
                .put("base", f.base).put("offset", f.offsetText).put("frame", f.frame?.let { JSONArray(it.toList()) } ?: JSONObject.NULL)
                .put("number", f.number)
            is PlaneFeature -> JSONObject().put("type", "plane").put("component", f.componentId).put("base", f.base)
                .put("baseFrame", JSONArray(f.baseFrame.toList())).put("offset", f.offsetText).put("angle", f.angleText).put("number", f.number)
            is JointFeature -> JSONObject().put("type", "joint").put("name", f.name).put("kind", f.record.kind.name)
                .put("moving", f.record.movingId).put("movingFrame", JSONArray(f.record.movingFrame.toList()))
                .put("fixed", f.record.fixedId).put("fixedFrame", JSONArray(f.record.fixedFrame.toList()))
                .put("flip", f.record.flip).put("value", f.record.value)
        }
    }

    private fun featureFromJson(o: JSONObject, sketches: List<Sketch>, files: Map<String, File>): Feature? {
        fun sk() = sketches.getOrNull(o.optInt("sketch", -1))
        val id = o.optInt("component", 1)
        val n = o.optInt("number", 1)
        fun op() = ExtrudeOp.entries.firstOrNull { it.name == o.optString("operation") } ?: ExtrudeOp.NewBody
        return when (o.optString("type")) {
            "testPart" -> TestPartFeature()
            "import" -> files[o.optString("geometry")]?.let { ImportFeature(o.optString("name"), it.absolutePath) }
            "insert" -> files[o.optString("geometry")]?.let { InsertFeature(o.optString("name"), it.absolutePath) }
            "addComponent" -> AddComponentFeature(o.optString("name"))
            "deleteComponent" -> DeleteComponentFeature(o.optInt("id"), o.optString("name"))
            "sketch" -> sk()?.let { SketchFeature(it, id, n) }
            "extrude" -> sk()?.let {
                ExtrudeFeature(it, id, ExtrudeSettings(operation = op(), symmetric = o.optBoolean("symmetric"), flip = o.optBoolean("flip"),
                    distanceText = o.optString("distance", "10"), offsetText = o.optString("offset", "0")), n)
            }
            "revolve" -> sk()?.let {
                RevolveSettings(operation = op(), axis = o.optInt("axis", 1),
                    line = o.optJSONArray("line")?.let { a -> doublesOf(a) }, angleText = o.optString("angle", "360"))
                    .let { st -> RevolveFeature(it, id, st, n) }
            }
            "fillet", "chamfer" -> EdgeFeature(o.optString("type") == "chamfer", id, refsFrom(o.optJSONArray("edges")), o.optString("size", "1 [mm]"), n)
            "shell" -> ShellFeature(id, refsFrom(o.optJSONArray("faces")), o.optString("thickness", "2 [mm]"), n)
            "hole" -> HoleFeature(id, doublesOf(o.optJSONArray("frame")), o.optString("diameter", "5 [mm]"), o.optString("depth", ""),
                o.optString("cbDiameter", ""), o.optString("cbDepth", ""), n)
            "pattern" -> refsFrom(o.optJSONArray("body")).firstOrNull()?.let {
                PatternFeature(id, it, o.optBoolean("round"), o.optInt("axis"), o.optString("count", "2"), o.optString("spacing", "10 [mm]"), o.optBoolean("join"), n)
            }
            "move" -> MoveFeature(id, o.optString("name"), MoveSettings(xText = o.optString("x", "0"), yText = o.optString("y", "0"),
                zText = o.optString("z", "0"), angleText = o.optString("angle", "0"), axis = o.optInt("axis", 2)))
            "combine" -> CombineFeature(o.optInt("target", 1), doublesOf(o.optJSONArray("targetPoint")), refsFrom(o.optJSONArray("tools")),
                o.optInt("operation"), o.optBoolean("keepTools"), n)
            "pressPull" -> refsFrom(o.optJSONArray("face")).firstOrNull()?.let { PressPullFeature(id, it, o.optString("distance", "5 [mm]"), n) }
            "draft" -> DraftFeature(id, refsFrom(o.optJSONArray("faces")), o.optInt("axis", 2), o.optString("angle", "3"), n)
            "mirror" -> refsFrom(o.optJSONArray("body")).firstOrNull()?.let {
                MirrorFeature(id, it, o.optString("base", "YZ"), o.optString("offset", "0 [mm]"),
                    if (o.isNull("frame")) null else doublesOf(o.optJSONArray("frame")), o.optBoolean("join"), n)
            }
            "sweep" -> sk()?.let { profile ->
                sketches.getOrNull(o.optInt("path", -1))?.let { path -> SweepFeature(profile, path, o.optInt("pathPiece", 0), id, op(), n) }
            }
            "loft" -> o.optJSONArray("sections")?.let { a -> (0 until a.length()).mapNotNull { sketches.getOrNull(a.getInt(it)) } }
                ?.takeIf { it.size >= 2 }?.let { LoftFeature(it, id, op(), n) }
            "split" -> refsFrom(o.optJSONArray("body")).firstOrNull()?.let {
                SplitFeature(id, it, o.optString("base", "XY"), o.optString("offset", "0 [mm]"),
                    if (o.isNull("frame")) null else doublesOf(o.optJSONArray("frame")), n)
            }
            "plane" -> PlaneFeature(id, o.optString("base", "XY"), doublesOf(o.optJSONArray("baseFrame")), o.optString("offset", "0 [mm]"),
                o.optString("angle", "0"), n)
            "joint" -> JointKind.entries.firstOrNull { it.name == o.optString("kind") }?.let { kind ->
                JointFeature(JointRecord(kind, o.getInt("moving"), doublesOf(o.optJSONArray("movingFrame")), o.getInt("fixed"),
                    doublesOf(o.optJSONArray("fixedFrame")), o.optBoolean("flip"), o.optDouble("value", 0.0)), o.optString("name"))
            }
            else -> null
        }
    }
}
