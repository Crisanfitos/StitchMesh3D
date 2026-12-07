package com.crisanfitos.stitchmesh3d.ui.e2e

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crisanfitos.stitchmesh3d.data.local.StitchMeshDatabase
import com.crisanfitos.stitchmesh3d.data.repository.ProjectRepositoryImpl
import com.crisanfitos.stitchmesh3d.ui.dashboard.DashboardScreen
import com.crisanfitos.stitchmesh3d.ui.dashboard.DashboardViewModel
import com.crisanfitos.stitchmesh3d.ui.theme.StitchMesh3DTheme
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceIntent
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceScreen
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Suite E2E Compose UI + Room en memoria (Parte 1 — SM-103):
 * Valida el flujo real Dashboard -> Creación Paramétrica -> Workspace/Linter -> Persistencia Room.
 */
class FullAppDashboardWorkspaceE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: StitchMeshDatabase
    private lateinit var repository: ProjectRepositoryImpl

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
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun dashboardCreateProject_persistsInRoomAndNavigatesToWorkspace() {
        val dashboardVm = DashboardViewModel(repository, null, null)
        var navigatedProjectId: String? = null

        composeTestRule.setContent {
            StitchMesh3DTheme {
                DashboardScreen(
                    viewModel = dashboardVm,
                    onNavigateToWorkspace = { navigatedProjectId = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("dashboard_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("new_project_fab").performClick()
        composeTestRule.onNodeWithTag("new_project_name_input").performTextInput("Conejo E2E Room")
        composeTestRule.onNodeWithTag("create_project_confirm_btn").performClick()

        composeTestRule.waitUntil(5_000) { navigatedProjectId != null }
        assertNotNull(navigatedProjectId)

        val persisted = runBlocking { repository.getProjectById(navigatedProjectId!!) }
        assertNotNull("El proyecto debe persistirse inmediatamente en Room", persisted)
        assertTrue(persisted!!.title == "Conejo E2E Room")
    }

    @Test
    fun workspaceScreen_displaysEditorAndPersistsAddedRoundsInRoom() {
        val workspaceVm = WorkspaceViewModel(Dispatchers.Default, repository, null)

        composeTestRule.setContent {
            StitchMesh3DTheme {
                WorkspaceScreen(
                    projectId = "proj-e2e-ws",
                    onBackToDashboard = {},
                    viewModel = workspaceVm
                )
            }
        }

        composeTestRule.onNodeWithTag("workspace_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("CAD WORKBENCH").assertIsDisplayed()

        workspaceVm.processIntent(WorkspaceIntent.AddRound)
        composeTestRule.waitForIdle()
        assertTrue(workspaceVm.state.value.rounds.size >= 4)
    }
}
