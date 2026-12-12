package app.styluscad.feature

import app.styluscad.tx
import app.styluscad.R
import android.content.Context
import android.net.Uri
import app.styluscad.NativeCore
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val label: String, val extension: String) {
    Stl("STL", "stl"), ThreeMf("3MF", "3mf"), Obj("OBJ", "obj"), Step("STEP", "step"),
    /** A sketch as a 2D drawing (laser cutters, CNC, other CAD). */
    Dxf("DXF", "dxf")
}

/**
 * Writes the design to a file the user picked. The C++ core writes to the
 * app's cache first (it needs a real path), then it's copied to the
 * destination. Call from a worker thread. Returns "" or an error message.
 */
object Exporter {
    /**
     * [inches]: STL and OBJ have no units; the numbers are written in inches
     * instead of mm (slicers expect mm). [dxf]: the drawing, for DXF.
     */
    fun export(context: Context, format: ExportFormat, destination: Uri, inches: Boolean = false, dxf: String? = null): String {
        val temp = File(context.cacheDir, "export.${format.extension}")
        try {
            val error = when (format) {
                ExportFormat.Step -> NativeCore.exportStep(temp.absolutePath)
                ExportFormat.Stl -> NativeCore.exportStl(temp.absolutePath).also { if (it.isEmpty()) stampStl(temp, inches) }
                ExportFormat.Obj -> NativeCore.exportObj(temp.absolutePath).also { if (it.isEmpty()) unitsObj(temp, inches) }
                ExportFormat.ThreeMf -> write3mf(temp)
                ExportFormat.Dxf -> if (dxf == null) tx(R.string.no_sketch_to_export) else { temp.writeText(dxf); "" }
            }
            if (error.isNotEmpty()) return error
            val out = context.contentResolver.openOutputStream(destination, "wt")
                ?: return tx(R.string.the_file_couldn_t_be_opened)
            out.use { temp.inputStream().use { input -> input.copyTo(it) } }
            return ""
        } catch (e: Exception) {
            return e.message ?: tx(R.string.the_file_couldn_t_be_saved)
        } finally {
            temp.delete()
        }
    }

    /**
     * STL has no unit field. Names the unit in the file's header/name line
     * (some programs read it), and rescales to inches when asked.
     */
    private fun stampStl(file: File, inches: Boolean) {
        val bytes = file.readBytes()
        val ascii = bytes.size > 5 && String(bytes, 0, 5) == "solid" && String(bytes, 0, minOf(bytes.size, 400)).contains("facet")
        val unit = if (inches) "inch" else "mm"
        if (ascii) {
            val k = 1 / 25.4
            val text = String(bytes).lines().mapIndexed { i, line ->
                when {
                    i == 0 -> "solid StylusCAD units=$unit"
                    inches && line.trimStart().startsWith("vertex") -> {
                        val parts = line.trim().split(Regex("\\s+"))
                        "      vertex " + parts.drop(1).joinToString(" ") { (it.toDouble() * k).toString() }
                    }
                    else -> line
                }
            }.joinToString("\n")
            file.writeText(text)
            return
        }
        if (bytes.size < 84) return
        val buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val header = "Stylus CAD export, units=$unit".toByteArray().copyOf(80)
        System.arraycopy(header, 0, bytes, 0, 80)
        if (inches) {
            val count = buf.getInt(80)
            for (t in 0 until count) {
                val base = 84 + t * 50 + 12 // skip the normal
                for (v in 0 until 9) {
                    val at = base + v * 4
                    if (at + 4 <= bytes.size) buf.putFloat(at, (buf.getFloat(at) / 25.4f))
                }
            }
        }
        file.writeBytes(bytes)
    }

    /** OBJ: a comment naming the unit, and vertices rescaled to inches when asked. */
    private fun unitsObj(file: File, inches: Boolean) {
        val k = 1 / 25.4
        val lines = file.readLines().map { line ->
            if (inches && line.startsWith("v ")) "v " + line.substring(2).trim().split(Regex("\\s+")).joinToString(" ") { (it.toDouble() * k).toString() }
            else line
        }
        file.writeText((listOf("# Stylus CAD export, units=" + (if (inches) "inch" else "mm")) + lines).joinToString("\n") + "\n")
    }

    /** A 3MF is a zip: content types, a relationship, and the model XML. */
    private fun write3mf(target: File): String {
        val model = File(target.parentFile, "3dmodel.model")
        try {
            val error = NativeCore.export3mfModel(model.absolutePath)
            if (error.isNotEmpty()) return error
            ZipOutputStream(target.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("[Content_Types].xml"))
                zip.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
 <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
 <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
</Types>
""".toByteArray()
                )
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("_rels/.rels"))
                zip.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
 <Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
</Relationships>
""".toByteArray()
                )
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("3D/3dmodel.model"))
                model.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            return ""
        } finally {
            model.delete()
        }
    }
}
