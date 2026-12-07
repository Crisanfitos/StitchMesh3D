package com.crisanfitos.stitchmesh3d.ui.workspace

import com.crisanfitos.stitchmesh3d.data.sync.SyncEngine
import com.crisanfitos.stitchmesh3d.domain.model.PartTopologyType
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.domain.model.SyncReport
import com.crisanfitos.stitchmesh3d.domain.model.SyncStatus
import com.crisanfitos.stitchmesh3d.domain.repository.ProjectRepository
import com.crisanfitos.stitchmesh3d.ui.assembly.AssemblyIntent
import com.crisanfitos.stitchmesh3d.ui.assembly.AssemblyViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class RuntimePersistenceWiringTest {

    private class InMemoryProjectRepository(initial: Project? = null) : ProjectRepository {
        private val store = mutableMapOf<String, Project>().apply {
            if (initial != null) put(initial.id, initial)
        }
        private val flow = MutableStateFlow(store.values.toList())

        override fun getAllProjectsFlow(): Flow<List<Project>> = flow
        override suspend fun getProjectById(projectId: String): Project? = store[projectId]
        override fun getProjectByIdFlow(projectId: String): Flow<Project?> =
            MutableStateFlow(store[projectId])

        override suspend fun insertOrUpdateProject(project: Project) {
            store[project.id] = project
            flow.value = store.values.toList()
        }

        override suspend fun deleteProjectById(projectId: String) {
            store.remove(projectId)
            flow.value = store.values.toList()
        }

        override suspend fun insertPart(part: ProjectPart) {}
        override suspend fun deletePartById(partId: String) {}
        override suspend fun insertRound(round: PatternRound) {}
        override suspend fun deleteRoundById(roundId: String) {}
        override suspend fun replaceRoundsForPart(partId: String, rounds: List<PatternRound>) {}
    }

    private class FakeSyncEngine : SyncEngine {
        private val _status = MutableStateFlow(SyncStatus.SYNCED)
        override val syncStatus: StateFlow<SyncStatus> = _status.asStateFlow()
        var pendingCalls = 0

        override fun markPendingChanges() {
            pendingCalls++
            _status.value = SyncStatus.PENDING
        }

        override suspend fun syncAllProjects(): Result<SyncReport> = Result.success(SyncReport())
    }

    @Test
    fun `AssemblyViewModel loads saved transforms from ProjectRepository and persists updates`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val projectId = "proj-sm094-assembly"
        val repo = InMemoryProjectRepository(
            Project(
                id = projectId,
                title = "Zorro Persisted",
                hookSizeMm = 3.0f,
                parts = listOf(
                    ProjectPart(
                        id = "part-head",
                        projectId = projectId,
                        name = "Cabeza",
                        topologyType = PartTopologyType.CLOSED_FILLED,
                        transformPositionX = 12f,
                        transformPositionY = 42f,
                        transformPositionZ = -5f,
                        transformRotationY = 90f,
                        rounds = listOf(
                            PatternRound(
                                id = "r1",
                                partId = "part-head",
                                roundNumber = 1,
                                rawInstruction = "AM 6 pb",
                                producedStitches = 6,
                                declaredStitches = 6
                            )
                        )
                    )
                )
            )
        )
        val syncEngine = FakeSyncEngine()
        val vm = AssemblyViewModel(dispatcher, repo, syncEngine)

        vm.processIntent(AssemblyIntent.LoadProject(projectId))
        advanceUntilIdle()

        assertEquals("Zorro Persisted", vm.state.value.projectTitle)
        assertEquals(42f, vm.state.value.transformsByPartId["part-head"]?.posY)

        vm.processIntent(AssemblyIntent.UpdatePosition("part-head", 20f, 55f, 4f))
        advanceUntilIdle()

        val saved = repo.getProjectById(projectId)
        assertNotNull(saved)
        val savedPart = saved!!.parts.first { it.id == "part-head" }
        assertEquals(20f, savedPart.transformPositionX, 0.01f)
        assertEquals(55f, savedPart.transformPositionY, 0.01f)
        assertEquals(4f, savedPart.transformPositionZ, 0.01f)
        assertTrue(syncEngine.pendingCalls >= 1)
    }

    @Test
    fun `WorkspaceViewModel preserves existing 3D transforms when persisting round edits to Room`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val projectId = "proj-sm094-workspace"
            val repo = InMemoryProjectRepository(
                Project(
                    id = projectId,
                    title = "Conejo",
                    hookSizeMm = 3.5f,
                    parts = listOf(
                        ProjectPart(
                            id = "part-body",
                            projectId = projectId,
                            name = "Cuerpo",
                            topologyType = PartTopologyType.CLOSED_FILLED,
                            transformPositionX = 18f,
                            transformPositionY = 30f,
                            transformPositionZ = -9f,
                            transformRotationZ = 15f,
                            rounds = listOf(
                                PatternRound(
                                    id = "r1",
                                    partId = "part-body",
                                    roundNumber = 1,
                                    rawInstruction = "AM 6 pb",
                                    producedStitches = 6,
                                    declaredStitches = 6
                                )
                            )
                        )
                    )
                )
            )
            val syncEngine = FakeSyncEngine()
            val vm = WorkspaceViewModel(dispatcher, repo, syncEngine)

            vm.processIntent(WorkspaceIntent.LoadProject(projectId))
            advanceUntilIdle()

            vm.processIntent(WorkspaceIntent.AddRound)
            advanceUntilIdle()

            val saved = repo.getProjectById(projectId)!!
            val bodyPart = saved.parts.first { it.id == "part-body" }
            assertEquals(18f, bodyPart.transformPositionX, 0.01f)
            assertEquals(30f, bodyPart.transformPositionY, 0.01f)
            assertEquals(-9f, bodyPart.transformPositionZ, 0.01f)
            assertEquals(15f, bodyPart.transformRotationZ, 0.01f)
            assertTrue(bodyPart.rounds.size >= 2)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
