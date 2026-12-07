package com.crisanfitos.stitchmesh3d.core.export

import android.content.Context
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.ui.export.GeneratedExportFileUiModel
import com.crisanfitos.stitchmesh3d.ui.export.components.ExportAssetFormat
import com.crisanfitos.stitchmesh3d.ui.export.components.ExportConfigurationState
import com.crisanfitos.stitchmesh3d.ui.export.components.ExportProgressState
import com.crisanfitos.stitchmesh3d.ui.export.components.MeshResolutionLevel
import com.crisanfitos.stitchmesh3d.ui.export.components.TelemetryLogLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

/**
 * Gestor de orquestación técnica de compilación de entregables (SM-057, SM-058, SM-088, RF-5.3).
 * Ejecuta la compilación de Fichas Técnicas PDF, especificaciones Markdown, mallas OBJ y glTF 2.0
 * de forma asíncrona en [Dispatchers.IO] emitiendo telemetría porcentual en tiempo real.
 */
object TechnicalExportManager {

    suspend fun executeExport(
        context: Context,
        project: Project,
        meshParts: List<ExportableMeshPart>,
        config: ExportConfigurationState,
        onProgress: (ExportProgressState) -> Unit
    ): List<GeneratedExportFileUiModel> {
        return executeExportToDirectory(
            project = project,
            meshParts = meshParts,
            config = config,
            outputDirectory = File(context.cacheDir, "exports"),
            onProgress = onProgress
        )
    }

    suspend fun executeExportToDirectory(
        project: Project,
        meshParts: List<ExportableMeshPart>,
        config: ExportConfigurationState,
        outputDirectory: File,
        onProgress: (ExportProgressState) -> Unit
    ): List<GeneratedExportFileUiModel> = withContext(Dispatchers.IO) {
        var progressState = ExportProgressState(
            progressFraction = 0.05f,
            currentStageTitle = "Iniciando compilador técnico..."
        ).appendLog("Inicializando compilador técnico StitchMesh 3D", TelemetryLogLevel.INFO, 0.05f)
        onProgress(progressState)

        val exportDir = outputDirectory.apply { mkdirs() }
        val safeBaseName = project.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "StitchMesh_Project" }
        val generatedFiles = mutableListOf<GeneratedExportFileUiModel>()

        // 1. PDF Ficha Técnica (Pantalla 13 -> 14)
        coroutineContext.ensureActive()
        if (ExportAssetFormat.PDF_SHEET in config.selectedFormats) {
            progressState = progressState.appendLog(
                "Compilando Ficha Técnica PDF con Muestra de Tensión 10x10 cm...",
                TelemetryLogLevel.ACTIVE,
                0.25f
            )
            onProgress(progressState)

            val pdfBytes = PatternSheetExporter.exportToPdfBytes(project)
            val pdfFile = File(exportDir, "${safeBaseName}_Ficha_Tecnica.pdf")
            pdfFile.writeBytes(pdfBytes)

            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = pdfFile.name,
                    mimeType = "application/pdf",
                    sizeBytes = pdfFile.length(),
                    localPathOrUri = pdfFile.absolutePath
                )
            )
            progressState = progressState.appendLog(
                "PDF generado con éxito (${(pdfFile.length() / 1024L).coerceAtLeast(1L)} KB)",
                TelemetryLogLevel.SUCCESS,
                0.45f
            )
            onProgress(progressState)
        }

        // 2. Patrón Markdown
        coroutineContext.ensureActive()
        if (ExportAssetFormat.MARKDOWN_SHEET in config.selectedFormats) {
            progressState = progressState.appendLog(
                "Exportando tabla de instrucciones y especificaciones a Markdown...",
                TelemetryLogLevel.ACTIVE,
                0.55f
            )
            onProgress(progressState)

            val mdText = PatternSheetExporter.exportToMarkdown(project)
            val mdFile = File(exportDir, "${safeBaseName}_Patron.md")
            mdFile.writeText(mdText)

            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = mdFile.name,
                    mimeType = "text/markdown",
                    sizeBytes = mdFile.length(),
                    localPathOrUri = mdFile.absolutePath
                )
            )
            progressState = progressState.appendLog(
                "Fichero Markdown generado con éxito",
                TelemetryLogLevel.SUCCESS,
                0.65f
            )
            onProgress(progressState)
        }

        // 3. Malla Wavefront OBJ + MTL
        coroutineContext.ensureActive()
        if (ExportAssetFormat.OBJ_MESH in config.selectedFormats) {
            progressState = progressState.appendLog(
                "Calculando geometría Wavefront OBJ (${config.meshResolution.labelEs}) y materiales MTL...",
                TelemetryLogLevel.ACTIVE,
                0.72f
            )
            onProgress(progressState)

            val rawParts = if (meshParts.isNotEmpty()) meshParts else listOf(
                ExportableMeshPart(
                    partId = "p-fallback",
                    name = project.parts.firstOrNull()?.name ?: "Pieza",
                    positions = floatArrayOf(0f, 0f, 0f, 10f, 0f, 0f, 0f, 10f, 0f),
                    normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
                    indices = intArrayOf(0, 1, 2)
                )
            )
            val effectiveParts = applyMeshResolution(rawParts, config.meshResolution)

            val mtlFileName = "${safeBaseName}_materials.mtl"
            val bundle = ModelExporter.exportToWavefrontObj(project.title, effectiveParts, mtlFileName)
            val objFile = File(exportDir, "${safeBaseName}.obj")
            objFile.writeText(bundle.objContent)
            val mtlFile = File(exportDir, mtlFileName)
            mtlFile.writeText(bundle.mtlContent)

            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = objFile.name,
                    mimeType = "model/obj",
                    sizeBytes = objFile.length(),
                    localPathOrUri = objFile.absolutePath
                )
            )
            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = mtlFile.name,
                    mimeType = "text/plain",
                    sizeBytes = mtlFile.length(),
                    localPathOrUri = mtlFile.absolutePath
                )
            )
            progressState = progressState.appendLog(
                "Malla OBJ exportada: ${bundle.totalVertices} vértices, ${bundle.totalFaces} caras",
                TelemetryLogLevel.SUCCESS,
                0.82f
            )
            onProgress(progressState)
        }

        // 4. Escena 3D glTF 2.0 / GLB
        coroutineContext.ensureActive()
        if (ExportAssetFormat.GLTF_MESH in config.selectedFormats) {
            progressState = progressState.appendLog(
                "Serializando buffers binarios glTF 2.0 y GLB (${config.meshResolution.labelEs})...",
                TelemetryLogLevel.ACTIVE,
                0.88f
            )
            onProgress(progressState)

            val rawParts = if (meshParts.isNotEmpty()) meshParts else listOf(
                ExportableMeshPart(
                    partId = "p-fallback",
                    name = project.parts.firstOrNull()?.name ?: "Pieza",
                    positions = floatArrayOf(0f, 0f, 0f, 10f, 0f, 0f, 0f, 10f, 0f),
                    normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
                    indices = intArrayOf(0, 1, 2)
                )
            )
            val effectiveParts = applyMeshResolution(rawParts, config.meshResolution)

            val gltfJson = ModelExporter.exportToGltfJson(project.title, effectiveParts)
            val gltfFile = File(exportDir, "${safeBaseName}.gltf")
            gltfFile.writeText(gltfJson)

            val glbBytes = ModelExporter.exportToGlb(project.title, effectiveParts)
            val glbFile = File(exportDir, "${safeBaseName}.glb")
            glbFile.writeBytes(glbBytes)

            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = gltfFile.name,
                    mimeType = "model/gltf+json",
                    sizeBytes = gltfFile.length(),
                    localPathOrUri = gltfFile.absolutePath
                )
            )
            generatedFiles.add(
                GeneratedExportFileUiModel(
                    fileName = glbFile.name,
                    mimeType = "model/gltf-binary",
                    sizeBytes = glbFile.length(),
                    localPathOrUri = glbFile.absolutePath
                )
            )
            progressState = progressState.appendLog(
                "glTF 2.0 y contenedor GLB binario completados",
                TelemetryLogLevel.SUCCESS,
                0.96f
            )
            onProgress(progressState)
        }

        progressState = progressState.appendLog(
            "Compilación técnica finalizada con ${generatedFiles.size} entregables",
            TelemetryLogLevel.SUCCESS,
            1.0f
        )
        onProgress(progressState)

        generatedFiles
    }

    /**
     * Aplica el nivel de resolución [MeshResolutionLevel] a cada pieza exportable (SM-098):
     * - [MeshResolutionLevel.LOW]: decima caras manteniendo al menos 1 triángulo.
     * - [MeshResolutionLevel.MEDIUM]: conserva la teselación base.
     * - [MeshResolutionLevel.HIGH_CAD]: subdivide cada triángulo en 4 sub-triángulos por punto medio.
     */
    fun applyMeshResolution(
        parts: List<ExportableMeshPart>,
        resolution: MeshResolutionLevel
    ): List<ExportableMeshPart> {
        return when (resolution) {
            MeshResolutionLevel.MEDIUM -> parts
            MeshResolutionLevel.LOW -> parts.map { decimatePart(it) }
            MeshResolutionLevel.HIGH_CAD -> parts.map { subdividePart(it) }
        }
    }

    private fun decimatePart(part: ExportableMeshPart): ExportableMeshPart {
        val triCount = part.indices.size / 3
        if (triCount < 4) return part
        val keptIndices = ArrayList<Int>((triCount / 2 + 1) * 3)
        for (t in 0 until triCount step 2) {
            keptIndices.add(part.indices[t * 3])
            keptIndices.add(part.indices[t * 3 + 1])
            keptIndices.add(part.indices[t * 3 + 2])
        }
        return part.copy(indices = keptIndices.toIntArray())
    }

    private fun subdividePart(part: ExportableMeshPart): ExportableMeshPart {
        val triCount = part.indices.size / 3
        if (triCount == 0 || part.positions.size < 9) return part

        val hasNormals = part.normals.size == part.positions.size
        val hasUvs = part.uvs.size == (part.positions.size / 3) * 2

        val positions = part.positions.toMutableList()
        val normals = if (hasNormals) part.normals.toMutableList() else mutableListOf()
        val uvs = if (hasUvs) part.uvs.toMutableList() else mutableListOf()
        val newIndices = ArrayList<Int>(triCount * 12)
        val midpointCache = HashMap<Long, Int>()

        fun getMidpoint(a: Int, b: Int): Int {
            val lo = minOf(a, b).toLong()
            val hi = maxOf(a, b).toLong()
            val key = (lo shl 32) or hi
            midpointCache[key]?.let { return it }

            val newIdx = positions.size / 3
            positions.add((positions[a * 3] + positions[b * 3]) * 0.5f)
            positions.add((positions[a * 3 + 1] + positions[b * 3 + 1]) * 0.5f)
            positions.add((positions[a * 3 + 2] + positions[b * 3 + 2]) * 0.5f)

            if (hasNormals) {
                val nx = (normals[a * 3] + normals[b * 3]) * 0.5f
                val ny = (normals[a * 3 + 1] + normals[b * 3 + 1]) * 0.5f
                val nz = (normals[a * 3 + 2] + normals[b * 3 + 2]) * 0.5f
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                normals.add(nx / len)
                normals.add(ny / len)
                normals.add(nz / len)
            }
            if (hasUvs) {
                uvs.add((uvs[a * 2] + uvs[b * 2]) * 0.5f)
                uvs.add((uvs[a * 2 + 1] + uvs[b * 2 + 1]) * 0.5f)
            }

            midpointCache[key] = newIdx
            return newIdx
        }

        for (t in 0 until triCount) {
            val i0 = part.indices[t * 3]
            val i1 = part.indices[t * 3 + 1]
            val i2 = part.indices[t * 3 + 2]

            val m01 = getMidpoint(i0, i1)
            val m12 = getMidpoint(i1, i2)
            val m20 = getMidpoint(i2, i0)

            newIndices.add(i0); newIndices.add(m01); newIndices.add(m20)
            newIndices.add(i1); newIndices.add(m12); newIndices.add(m01)
            newIndices.add(i2); newIndices.add(m20); newIndices.add(m12)
            newIndices.add(m01); newIndices.add(m12); newIndices.add(m20)
        }

        return part.copy(
            positions = positions.toFloatArray(),
            normals = if (hasNormals) normals.toFloatArray() else part.normals,
            uvs = if (hasUvs) uvs.toFloatArray() else part.uvs,
            indices = newIndices.toIntArray()
        )
    }
}
