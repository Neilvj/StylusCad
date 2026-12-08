package app.styluscad.feature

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
    private const val VERSION = 1

    fun save(context: Context, uri: Uri, data: ProjectData): String {
        if (NativeCore.designIsMeshOnly()) {
            return "Designs made from an STL mesh can't be saved as projects yet. Export the design instead."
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
                        .put("sketches", JSONArray(data.sketches.filter { data.owners[it] == c.id }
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
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: return "The file couldn't be opened for writing."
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
            return e.message ?: "The project couldn't be saved."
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
            val input = context.contentResolver.openInputStream(uri) ?: return "The file couldn't be opened." to null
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
                    }
                }
            }
            val project = json ?: return "This isn't a Stylus CAD project." to null
            if (project.optString("format") != FORMAT) return "This isn't a Stylus CAD project." to null
            if (project.optInt("version") > VERSION) return "This project was made with a newer version of the app." to null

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
            // Version 1 files from before components stored activeComponent as "root".
            val active = project.opt("activeComponent").let { if (it is Number) it.toInt() else 0 }
            val error = NativeCore.loadComponents(
                names.toTypedArray(), paths.toTypedArray(), visible.toBooleanArray(), placements.toDoubleArray(), active,
            )
            if (error.isNotEmpty()) return error to null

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
            )
        } catch (e: Exception) {
            return (e.message ?: "The project couldn't be read.") to null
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
            val input = context.contentResolver.openInputStream(uri) ?: return "The file couldn't be opened."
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
            val project = json ?: return "This isn't a Stylus CAD project."
            if (project.optString("format") != FORMAT) return "This isn't a Stylus CAD project."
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
            if (paths.isEmpty()) return "That design has no bodies to insert."
            return NativeCore.insertBrepComponent(name, paths.toTypedArray(), placements.toDoubleArray())
        } catch (e: Exception) {
            return e.message ?: "The design couldn't be inserted."
        } finally {
            temp.forEach { it.delete() }
        }
    }

    // ---- Sketches as JSON: points by index (0 is the fixed origin) ----

    private fun sketchToJson(s: Sketch, hidden: Boolean): JSONObject {
        val pointIndex = s.points.withIndex().associate { it.value to it.index }
        val entityIndex = s.entities.withIndex().associate { it.value to it.index }
        return JSONObject()
            .put("plane", s.plane.name)
            .put("hidden", hidden)
            .put("points", JSONArray(s.points.map { JSONArray(listOf(it.x, it.y, it.fixed)) }))
            .put("entities", JSONArray(s.entities.map { e ->
                when (e) {
                    is SketchEntity.Line -> JSONObject().put("type", "line")
                        .put("a", pointIndex.getValue(e.start)).put("b", pointIndex.getValue(e.end))
                    is SketchEntity.Circle -> JSONObject().put("type", "circle")
                        .put("c", pointIndex.getValue(e.center)).put("r", e.radius)
                }
            }))
            .put("constraints", JSONArray(s.constraints.map { c ->
                JSONObject()
                    .put("type", c.type.name)
                    .put("a", pointIndex.getValue(c.a))
                    .put("b", c.b?.let { pointIndex.getValue(it) } ?: -1)
                    .put("circle", c.circle?.let { entityIndex.getValue(it) } ?: -1)
                    .put("value", c.value)
                    .put("owner", c.owner?.let { entityIndex.getValue(it) } ?: -1)
            }))
    }

    private fun sketchFromJson(obj: JSONObject): Sketch {
        val s = Sketch(SketchPlane.valueOf(obj.getString("plane")))
        val pts = obj.getJSONArray("points")
        for (i in 1 until pts.length()) { // 0 is the origin, made by Sketch itself
            val p = pts.getJSONArray(i)
            s.addPoint(p.getDouble(0), p.getDouble(1))
        }
        val ents = obj.getJSONArray("entities")
        for (i in 0 until ents.length()) {
            val e = ents.getJSONObject(i)
            s.entities += when (e.getString("type")) {
                "circle" -> SketchEntity.Circle(s.points[e.getInt("c")], e.getDouble("r"))
                else -> SketchEntity.Line(s.points[e.getInt("a")], s.points[e.getInt("b")])
            }
        }
        val cons = obj.getJSONArray("constraints")
        for (i in 0 until cons.length()) {
            val c = cons.getJSONObject(i)
            val b = c.getInt("b")
            val circle = c.getInt("circle")
            val owner = c.getInt("owner")
            s.constraints += Constraint(
                type = ConstraintType.valueOf(c.getString("type")),
                a = s.points[c.getInt("a")],
                b = if (b >= 0) s.points[b] else null,
                circle = if (circle >= 0) s.entities[circle] as SketchEntity.Circle else null,
                value = c.getDouble("value"),
                owner = if (owner >= 0) s.entities[owner] else null,
            )
        }
        s.solve() // works out degrees of freedom again
        return s
    }
}
