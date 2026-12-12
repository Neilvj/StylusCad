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
    Stl("STL", "stl"), ThreeMf("3MF", "3mf"), Obj("OBJ", "obj"), Step("STEP", "step")
}

/**
 * Writes the design to a file the user picked. The C++ core writes to the
 * app's cache first (it needs a real path), then it's copied to the
 * destination. Call from a worker thread. Returns "" or an error message.
 */
object Exporter {
    fun export(context: Context, format: ExportFormat, destination: Uri): String {
        val temp = File(context.cacheDir, "export.${format.extension}")
        try {
            val error = when (format) {
                ExportFormat.Step -> NativeCore.exportStep(temp.absolutePath)
                ExportFormat.Stl -> NativeCore.exportStl(temp.absolutePath)
                ExportFormat.Obj -> NativeCore.exportObj(temp.absolutePath)
                ExportFormat.ThreeMf -> write3mf(temp)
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
