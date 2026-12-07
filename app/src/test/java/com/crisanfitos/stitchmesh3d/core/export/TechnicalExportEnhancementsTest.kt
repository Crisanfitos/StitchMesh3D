package com.crisanfitos.stitchmesh3d.core.export

import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.ui.export.components.ExportAssetFormat
import com.crisanfitos.stitchmesh3d.ui.export.components.ExportConfigurationState
import com.crisanfitos.stitchmesh3d.ui.export.components.MeshResolutionLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class TechnicalExportEnhancementsTest {

    private fun sampleQuadGridPart(): ExportableMeshPart {
        // 4 triangles forming a 2x1 strip (6 vertices)
        return ExportableMeshPart(
            partId = "p1",
            name = "Cabeza",
            positions = floatArrayOf(
                0f, 0f, 0f,
                10f, 0f, 0f,
                20f, 0f, 0f,
                0f, 10f, 0f,
                10f, 10f, 0f,
                20f, 10f, 0f
            ),
            normals = floatArrayOf(
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f
            ),
            uvs = floatArrayOf(
                0f, 0f, 0.5f, 0f, 1f, 0f,
                0f, 1f, 0.5f, 1f, 1f, 1f
            ),
            indices = intArrayOf(
                0, 1, 3,
                1, 4, 3,
                1, 2, 4,
                2, 5, 4
            )
        )
    }

    @Test
    fun `applyMeshResolution scales face count strictly LOW less than MEDIUM less than HIGH_CAD`() {
        val base = listOf(sampleQuadGridPart())

        val low = TechnicalExportManager.applyMeshResolution(base, MeshResolutionLevel.LOW).first()
        val med = TechnicalExportManager.applyMeshResolution(base, MeshResolutionLevel.MEDIUM).first()
        val high = TechnicalExportManager.applyMeshResolution(base, MeshResolutionLevel.HIGH_CAD).first()

        val lowFaces = low.indices.size / 3
        val medFaces = med.indices.size / 3
        val highFaces = high.indices.size / 3

        assertEquals(2, lowFaces)
        assertEquals(4, medFaces)
        assertEquals(16, highFaces)
        assertTrue(lowFaces < medFaces && medFaces < highFaces)
    }

    @Test
    fun `executeExportToDirectory respects MeshResolutionLevel in exported OBJ face count`() = runTest {
        val tempDir: File = createTempDirectory("sm098_export_test").toFile()
        try {
            val project = Project(id = "p-res", title = "Test Resolucion")
            val parts = listOf(sampleQuadGridPart())

            val lowFiles = TechnicalExportManager.executeExportToDirectory(
                project = project,
                meshParts = parts,
                config = ExportConfigurationState(
                    selectedFormats = setOf(ExportAssetFormat.OBJ_MESH),
                    meshResolution = MeshResolutionLevel.LOW
                ),
                outputDirectory = File(tempDir, "low"),
                onProgress = {}
            )
            val highFiles = TechnicalExportManager.executeExportToDirectory(
                project = project,
                meshParts = parts,
                config = ExportConfigurationState(
                    selectedFormats = setOf(ExportAssetFormat.OBJ_MESH),
                    meshResolution = MeshResolutionLevel.HIGH_CAD
                ),
                outputDirectory = File(tempDir, "high"),
                onProgress = {}
            )

            val lowObj = File(lowFiles.first { it.fileName.endsWith(".obj") }.localPathOrUri).readText()
            val highObj = File(highFiles.first { it.fileName.endsWith(".obj") }.localPathOrUri).readText()

            val lowFaceLines = lowObj.lines().count { it.startsWith("f ") }
            val highFaceLines = highObj.lines().count { it.startsWith("f ") }
            assertEquals(2, lowFaceLines)
            assertEquals(16, highFaceLines)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `executeExportToDirectory cancels cleanly when parent coroutine job is cancelled`() = runTest {
        val tempDir: File = createTempDirectory("sm098_cancel_test").toFile()
        try {
            var completed = false
            val job = launch {
                try {
                    TechnicalExportManager.executeExportToDirectory(
                        project = Project(id = "p-cancel", title = "Cancel Test"),
                        meshParts = listOf(sampleQuadGridPart()),
                        config = ExportConfigurationState(
                            selectedFormats = setOf(ExportAssetFormat.MARKDOWN_SHEET, ExportAssetFormat.OBJ_MESH),
                            meshResolution = MeshResolutionLevel.HIGH_CAD
                        ),
                        outputDirectory = tempDir,
                        onProgress = {}
                    )
                    completed = true
                } catch (_: CancellationException) {
                    completed = false
                }
            }
            job.cancel()
            job.join()
            assertTrue(job.isCancelled)
            assertTrue(!completed)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
