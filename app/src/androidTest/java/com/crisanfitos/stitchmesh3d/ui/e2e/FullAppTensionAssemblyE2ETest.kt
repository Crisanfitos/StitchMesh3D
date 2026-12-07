package com.crisanfitos.stitchmesh3d.ui.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crisanfitos.stitchmesh3d.data.local.StitchMeshDatabase
import com.crisanfitos.stitchmesh3d.data.repository.ProjectRepositoryImpl
import com.crisanfitos.stitchmesh3d.domain.model.PartTopologyType
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.ui.assembly.AssemblyIntent
import com.crisanfitos.stitchmesh3d.ui.assembly.AssemblyViewModel
import com.crisanfitos.stitchmesh3d.ui.assembly.MultiPartAssemblyScreen
import com.crisanfitos.stitchmesh3d.ui.tension.TensionCalibratorScreen
import com.crisanfitos.stitchmesh3d.ui.tension.TensionIntent
import com.crisanfitos.stitchmesh3d.ui.tension.TensionViewModel
import com.crisanfitos.stitchmesh3d.ui.theme.StitchMesh3DTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Suite E2E Compose UI + Room en memoria (Parte 2 — SM-104):
 * Valida Calibrador de Muestra de Tensión y Ensamblador 3D Multipieza respaldados por Room.
 */
class FullAppTensionAssemblyE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: StitchMeshDatabase
    private lateinit var repository: ProjectRepositoryImpl

    private val seedProjectId = "proj-e2e-02"

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            StitchMeshDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = ProjectRepositoryImpl(
            database = db,
            projectDao = db.projectDao(),
            projectPartDao = db.projectPartDao(),
            patternRoundDao = db.patternRoundDao()
        )
        runBlocking {
            repository.insertOrUpdateProject(
                Project(
                    id = seedProjectId,
                    title = "Zorro E2E Parte 2",
                    hookSizeMm = 3.5f,
                    parts = listOf(
                        ProjectPart(
                            id = "p-torso",
                            projectId = seedProjectId,
                            name = "Cuerpo",
                            topologyType = PartTopologyType.CLOSED_FILLED,
                            rounds = listOf(
                                PatternRound("r1", "p-torso", 1, "AM 6", producedStitches = 6, declaredStitches = 6)
                            )
                        )
                    )
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tensionCalibratorScreen_appliesAndPersistsCustomSwatchInRoom() {
        val tensionVm = TensionViewModel(Dispatchers.Default, repository, null)
        var navigatedBack = false

        composeTestRule.setContent {
            StitchMesh3DTheme {
                TensionCalibratorScreen(
                    projectId = seedProjectId,
                    onBackClick = { navigatedBack = true },
                    viewModel = tensionVm
                )
            }
        }

        composeTestRule.onNodeWithTag("tension_screen").assertIsDisplayed()
        tensionVm.processIntent(TensionIntent.SetStitches(12))
        tensionVm.processIntent(TensionIntent.SetRounds(14))
        tensionVm.processIntent(TensionIntent.ApplyCalibration)

        composeTestRule.waitUntil(5_000) { navigatedBack }

        val reloaded = runBlocking { repository.getProjectById(seedProjectId) }
        assertNotNull(reloaded?.customStitchWidthMm)
        assertEquals(100f / 12f, reloaded!!.customStitchWidthMm!!, 0.05f)
    }

    @Test
    fun assemblyScreen_loadsFromRoomAndPersistsGizmoTransform() {
        val assemblyVm = AssemblyViewModel(Dispatchers.Default, repository, null)

        composeTestRule.setContent {
            StitchMesh3DTheme {
                MultiPartAssemblyScreen(
                    projectId = seedProjectId,
                    onBackClick = {},
                    viewModel = assemblyVm
                )
            }
        }

        composeTestRule.onNodeWithTag("assembly_top_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("assembly_viewport_3d").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gizmo_rotate_btn").performClick()
        composeTestRule.onNodeWithTag("gizmo_translate_btn").performClick()

        assemblyVm.processIntent(AssemblyIntent.UpdatePosition("p-torso", 15f, 25f, -5f))
        composeTestRule.waitForIdle()

        composeTestRule.waitUntil(5_000) {
            runBlocking {
                val p = repository.getProjectById(seedProjectId)?.parts?.firstOrNull { it.id == "p-torso" }
                p != null && p.transformPositionX == 15f
            }
        }
    }
}
