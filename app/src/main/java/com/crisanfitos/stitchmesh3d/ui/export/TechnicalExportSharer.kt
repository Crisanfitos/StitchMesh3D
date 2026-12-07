package com.crisanfitos.stitchmesh3d.ui.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Utilidad de interacción con el sistema operativo Android para compartir ficheros exportados
 * mediante [FileProvider] y Storage Access Framework (SM-058, SM-088).
 */
object TechnicalExportSharer {

    /**
     * Lanza el Intent nativo de compartición de Android con los URIs seguros generados por [FileProvider].
     */
    fun shareFiles(context: Context, files: List<GeneratedExportFileUiModel>) {
        if (files.isEmpty()) return

        val uris = ArrayList<Uri>()
        for (f in files) {
            val file = File(f.localPathOrUri)
            if (file.exists()) {
                val uri = runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                }.getOrNull()
                if (uri != null) {
                    uris.add(uri)
                }
            }
        }

        if (uris.isEmpty()) {
            Toast.makeText(context, "No se encontraron ficheros para compartir", Toast.LENGTH_SHORT).show()
            return
        }

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = files.first().mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val chooser = Intent.createChooser(intent, "Compartir entregables técnicos StitchMesh")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /**
     * Guarda realmente los entregables técnicos en Descargas/StitchMesh3D (MediaStore API 29+)
     * o en el directorio público de Documentos de la app (API 26–28) y notifica al usuario (SM-098).
     */
    fun saveFilesFeedback(context: Context, files: List<GeneratedExportFileUiModel>): Int {
        if (files.isEmpty()) return 0

        var savedCount = 0
        for (item in files) {
            val sourceFile = File(item.localPathOrUri)
            if (!sourceFile.exists()) continue

            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, item.fileName)
                        put(MediaStore.Downloads.MIME_TYPE, item.mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/StitchMesh3D")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                }.getOrDefault(false)
            } else {
                runCatching {
                    val targetDir = File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
                        "StitchMesh3D"
                    ).apply { mkdirs() }
                    sourceFile.copyTo(File(targetDir, item.fileName), overwrite = true)
                    true
                }.getOrDefault(false)
            }

            if (ok) savedCount++
        }

        val message = if (savedCount > 0) {
            "Guardados $savedCount ficheros en Descargas/StitchMesh3D"
        } else {
            "No se pudieron guardar los ficheros en el dispositivo"
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        return savedCount
    }
}
