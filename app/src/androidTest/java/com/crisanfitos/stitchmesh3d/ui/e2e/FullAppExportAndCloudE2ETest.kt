package com.crisanfitos.stitchmesh3d.ui.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.crisanfitos.stitchmesh3d.core.export.ExportableMeshPart
import com.crisanfitos.stitchmesh3d.domain.model.AuthState
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.ui.dashboard.dialogs.CloudAccountDialog
import com.crisanfitos.stitchmesh3d.ui.theme.StitchMesh3DTheme
import com.crisanfitos.stitchmesh3d.ui.workspace.dialogs.ExportTechnicalDialog
import org.junit.Rule
import org.junit.Test

/**
 * Suite E2E Compose UI (Parte 3 — SM-105):
 * Valida el flujo completo de Exportación Técnica en 3 etapas y el diálogo de Cuenta Cloud/Sync.
 */
class FullAppExportAndCloudE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun exportTechnicalDialog_runsThreeStagesFromConfigToSuccess() {
        val sampleProject = Project(
            id = "proj-e2e-export",
            title = "Zorro Export E2E",
            hookSizeMm = 3.5f,
            parts = listOf(
                ProjectPart(
                    id = "p1",
                    projectId = "proj-e2e-export",
                    name = "Cabeza",
                    rounds = listOf(
                        PatternRound("r1", "p1", 1, "AM 6", producedStitches = 6, declaredStitches = 6)
                    )
                )
            )
        )
        val sampleMeshParts = listOf(
            ExportableMeshPart(
                partId = "p1",
                name = "Cabeza",
                positions = floatArrayOf(0f, 0f, 0f, 10f, 0f, 0f, 0f, 10f, 0f),
                normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
                indices = intArrayOf(0, 1, 2)
            )
        )

        composeTestRule.setContent {
            StitchMesh3DTheme {
                ExportTechnicalDialog(
                    projectTitle = sampleProject.title,
                    project = sampleProject,
                    meshParts = sampleMeshParts,
                    onDismiss = {}
                )
            }
        }

        // Etapa 1: CONFIGURATION
        composeTestRule.onNodeWithTag("export_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_confirm_btn").performClick()

        // Etapa 2 -> Etapa 3: SUCCESS
        composeTestRule.waitUntil(10_000) {
            runCatching {
                composeTestRule.onNodeWithText("Exportación Completada").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
    }

    @Test
    fun cloudAccountDialog_displaysSignInFormWhenUnauthenticated() {
        composeTestRule.setContent {
            StitchMesh3DTheme {
                CloudAccountDialog(
                    authState = AuthState.Unauthenticated,
                    onDismiss = {},
                    onSignIn = { _, _ -> },
                    onSignUp = { _, _, _, _ -> },
                    onUpdateProfile = { _, _ -> },
                    onSignOut = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Iniciar Sesión en Supabase").assertIsDisplayed()
    }
}
