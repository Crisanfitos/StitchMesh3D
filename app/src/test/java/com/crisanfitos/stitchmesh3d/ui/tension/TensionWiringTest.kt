package com.crisanfitos.stitchmesh3d.ui.tension

import com.crisanfitos.stitchmesh3d.core.gauge.SwatchCalibrator
import com.crisanfitos.stitchmesh3d.domain.model.PartTopologyType
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.domain.repository.ProjectRepository
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceIntent
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TensionWiringTest {

    private class InMemoryRepo(initial: Project) : ProjectRepository {
        private val store = mutableMapOf(initial.id to initial)
        override fun getAllProjectsFlow(): Flow<List<Project>> = MutableStateFlow(store.values.toList())
        override suspend fun getProjectById(projectId: String): Project? = store[projectId]
        override fun getProjectByIdFlow(projectId: String): Flow<Project?> = MutableStateFlow(store[projectId])
        override suspend fun insertOrUpdateProject(project: Project) { store[project.id] = project }
        override suspend fun deleteProjectById(projectId: String) { store.remove(projectId) }
        override suspend fun insertPart(part: ProjectPart) {}
        override suspend fun deletePartById(partId: String) {}
        override suspend fun insertRound(round: PatternRound) {}
        override suspend fun deleteRoundById(roundId: String) {}
        override suspend fun replaceRoundsForPart(partId: String, rounds: List<PatternRound>) {}
    }

    @Test
    fun `SwatchCalibrator calibrateFrom10x10Cm preserves fractional precision without integer truncation`() {
        val result = SwatchCalibrator.calibrateFrom10x10Cm(
            stitchesIn10Cm = 18.5f,
            roundsIn10Cm = 20.5f
        )
        assertTrue(result.isSuccess)
        val standard = result.getOrThrow().customStandard
        assertEquals(100f / 18.5f, standard.stitchWidthMm, 0.001f)
        assertEquals(100f / 20.5f, standard.stitchHeightMm, 0.001f)
    }

    @Test
    fun `TensionViewModel persists calibrated swatch to Room and WorkspaceViewModel scales 3D mesh`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val projectId = "proj-sm095-tension"
            val repo = InMemoryRepo(
                Project(
                    id = projectId,
                    title = "Amigurumi Tensión",
                    hookSizeMm = 3.5f,
                    parts = listOf(
                        ProjectPart(
                            id = "p-head",
                            projectId = projectId,
                            name = "Cabeza",
                            topologyType = PartTopologyType.CLOSED_FILLED,
                            rounds = listOf(
                                PatternRound("r1", "p-head", 1, "AM 6", producedStitches = 6, declaredStitches = 6),
                                PatternRound("r2", "p-head", 2, "6 aum", consumedStitches = 6, producedStitches = 12, declaredStitches = 12),
                                PatternRound("r3", "p-head", 3, "[1 pb, 1 aum] * 6", consumedStitches = 12, producedStitches = 18, declaredStitches = 18)
                            )
                        )
                    )
                )
            )

            val workspaceVm = WorkspaceViewModel(dispatcher, repo, null)
            workspaceVm.processIntent(WorkspaceIntent.LoadProject(projectId))
            advanceUntilIdle()
            val baselineHeight = meshHeightY(workspaceVm.state.value.meshGeometry!!.vertexPositions)

            // Calibrate looser tension (10 stitches/10cm -> 10mm per stitch, 10 rounds/10cm -> 10mm per round)
            val tensionVm = TensionViewModel(dispatcher, repo, null)
            tensionVm.processIntent(TensionIntent.LoadProject(projectId))
            advanceUntilIdle()
            tensionVm.processIntent(TensionIntent.SetStitches(10))
            tensionVm.processIntent(TensionIntent.SetRounds(10))
            tensionVm.processIntent(TensionIntent.ApplyCalibration)
            advanceUntilIdle()

            val savedProject = repo.getProjectById(projectId)
            assertNotNull(savedProject?.customStitchWidthMm)
            assertEquals(10f, savedProject!!.customStitchWidthMm!!, 0.01f)
            assertEquals(10f, savedProject.customStitchHeightMm!!, 0.01f)

            // Returning to Workspace refreshes custom tension and scales the 3D mesh larger
            workspaceVm.processIntent(WorkspaceIntent.SyncFromSession)
            advanceUntilIdle()
            val calibratedHeight = meshHeightY(workspaceVm.state.value.meshGeometry!!.vertexPositions)
            assertTrue(
                "Expected calibrated height ($calibratedHeight) > baseline height ($baselineHeight)",
                calibratedHeight > baselineHeight
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun meshHeightY(positions: FloatArray): Float {
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var i = 1
        while (i < positions.size) {
            val y = positions[i]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            i += 3
        }
        return if (maxY > minY) maxY - minY else 0f
    }
}
