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

/** Everything a project file holds, apart from the solid (kept in the C++ core). */
data class ProjectData(
    val name: String,
    val kind: DesignKind,
    val timeline: List<String>,
    val sketches: List<Sketch>,
    val hidden: Set<Sketch>,
    val sketchCount: Int,
    val extrudeCount: Int,
)

/**
 * Project files (.stcad): a zip with project.json and one .brep file of
 * exact geometry per component. Version 1 has a single root component;
 * the component list is there so assemblies fit the same format.
 *
 *   project.json
 *   components/root.brep   (missing when the design has no solid yet)
 *
 * Call from a worker thread. Save/load return "" or an error message.
 */
object ProjectFile {
    const val EXTENSION = "stcad"
    private const val FORMAT = "stylus-cad-project"
    private const val VERSION = 1
    private const val ROOT = "root"
    private val IDENTITY = listOf(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)

    fun save(context: Context, uri: Uri, data: ProjectData): String {
        if (NativeCore.designIsMeshOnly()) {
            return "Designs made from an STL mesh can't be saved as projects yet. Export the design instead."
        }
        val brep = File(context.cacheDir, "$ROOT.brep")
        try {
            val hasShape = NativeCore.designHasShape()
            if (hasShape) {
                val error = NativeCore.saveBrep(brep.absolutePath)
                if (error.isNotEmpty()) return error
            }
            val json = JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("name", data.name)
                .put("kind", data.kind.fileName)
                .put("timeline", JSONArray(data.timeline))
                .put("sketchCount", data.sketchCount)
                .put("extrudeCount", data.extrudeCount)
                .put("activeComponent", ROOT)
                .put("components", JSONArray().put(
                    JSONObject()
                        .put("id", ROOT)
                        .put("name", data.name)
                        .put("parent", JSONObject.NULL)
                        .put("transform", JSONArray(IDENTITY))
                        .put("visible", true)
                        .put("geometry", if (hasShape) "components/$ROOT.brep" else JSONObject.NULL)
                        .put("sketches", JSONArray(data.sketches.map { sketchToJson(it, it in data.hidden) }))
                ))
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: return "The file couldn't be opened for writing."
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("project.json"))
                zip.write(json.toString(2).toByteArray())
                zip.closeEntry()
                if (hasShape) {
                    zip.putNextEntry(ZipEntry("components/$ROOT.brep"))
                    brep.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            return ""
        } catch (e: Exception) {
            return e.message ?: "The project couldn't be saved."
        } finally {
            brep.delete()
        }
    }

    /** Reads a project; on success the core holds its solid and the data is returned. */
    fun load(context: Context, uri: Uri): Pair<String, ProjectData?> {
        val brep = File(context.cacheDir, "open.brep")
        try {
            var json: JSONObject? = null
            var hasBrep = false
            val input = context.contentResolver.openInputStream(uri) ?: return "The file couldn't be opened." to null
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when (entry.name) {
                        "project.json" -> json = JSONObject(zip.readBytes().decodeToString())
                        "components/$ROOT.brep" -> { brep.outputStream().use { zip.copyTo(it) }; hasBrep = true }
                    }
                }
            }
            val project = json ?: return "This isn't a Stylus CAD project." to null
            if (project.optString("format") != FORMAT) return "This isn't a Stylus CAD project." to null
            if (project.optInt("version") > VERSION) return "This project was made with a newer version of the app." to null

            val root = project.getJSONArray("components").getJSONObject(0)
            val sketches = ArrayList<Sketch>()
            val hidden = HashSet<Sketch>()
            val list = root.optJSONArray("sketches") ?: JSONArray()
            for (i in 0 until list.length()) {
                val obj = list.getJSONObject(i)
                val sketch = sketchFromJson(obj)
                sketches += sketch
                if (obj.optBoolean("hidden")) hidden += sketch
            }

            val error = if (hasBrep) NativeCore.loadBrep(brep.absolutePath) else { NativeCore.newDesign(); "" }
            if (error.isNotEmpty()) return error to null

            val timeline = project.optJSONArray("timeline")?.let { t -> (0 until t.length()).map { t.getString(it) } } ?: emptyList()
            val kind = DesignKind.entries.firstOrNull { it.fileName == project.optString("kind") } ?: DesignKind.Part
            return "" to ProjectData(
                name = project.optString("name", "Untitled"),
                kind = kind,
                timeline = timeline,
                sketches = sketches,
                hidden = hidden,
                sketchCount = project.optInt("sketchCount", sketches.size),
                extrudeCount = project.optInt("extrudeCount", 0),
            )
        } catch (e: Exception) {
            return (e.message ?: "The project couldn't be read.") to null
        } finally {
            brep.delete()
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
