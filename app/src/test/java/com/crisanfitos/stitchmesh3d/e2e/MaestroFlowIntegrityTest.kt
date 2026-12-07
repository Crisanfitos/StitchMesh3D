package com.crisanfitos.stitchmesh3d.e2e

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verificación JVM automatizada en CI de la integridad estructural de toda la suite E2E Maestro (SM-105).
 */
class MaestroFlowIntegrityTest {

    private fun resolveMaestroDir(): File {
        val candidates = listOf(File("../.maestro"), File(".maestro"))
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("No se encontró el directorio .maestro")
    }

    @Test
    fun `all Maestro YAML flows declare StitchMesh appId and non-empty steps`() {
        val maestroDir = resolveMaestroDir()
        val yamlFiles = maestroDir.listFiles { f -> f.isFile && f.extension == "yaml" }?.toList().orEmpty()

        assertTrue("Se esperaban al menos 12 flujos Maestro E2E, encontrados: ${yamlFiles.size}", yamlFiles.size >= 12)

        for (file in yamlFiles) {
            val content = file.readText()
            assertTrue(
                "El flujo ${file.name} debe declarar appId: com.crisanfitos.stitchmesh3d",
                content.contains("appId: com.crisanfitos.stitchmesh3d")
            )
            assertTrue(
                "El flujo ${file.name} debe contener separador YAML '---'",
                content.contains("---")
            )
            assertTrue(
                "El flujo ${file.name} debe incluir al menos una acción de lanzamiento o aserción",
                content.contains("launchApp") || content.contains("assertVisible")
            )
        }
    }

    @Test
    fun `unified E2E runner script exists and references full-app E2E suite flows`() {
        val maestroDir = resolveMaestroDir()
        val runner = File(maestroDir, "run-all-e2e.sh")
        assertTrue("Debe existir .maestro/run-all-e2e.sh", runner.exists())

        val script = runner.readText()
        assertTrue(script.contains("full-e2e-01-dashboard-workspace-linter.yaml"))
        assertTrue(script.contains("full-e2e-02-tension-viewport-assembly.yaml"))
        assertTrue(script.contains("full-e2e-03-export-and-cloud-account.yaml"))
    }
}
