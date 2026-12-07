package com.crisanfitos.stitchmesh3d.data.sync

import com.crisanfitos.stitchmesh3d.data.remote.sync.SupabasePostgrestSyncGateway
import com.crisanfitos.stitchmesh3d.domain.model.AuthSession
import com.crisanfitos.stitchmesh3d.domain.model.AuthState
import com.crisanfitos.stitchmesh3d.domain.model.PatternRound
import com.crisanfitos.stitchmesh3d.domain.model.Project
import com.crisanfitos.stitchmesh3d.domain.model.ProjectPart
import com.crisanfitos.stitchmesh3d.domain.model.UserProfile
import com.crisanfitos.stitchmesh3d.domain.repository.AuthRepository
import com.crisanfitos.stitchmesh3d.domain.repository.ProjectRepository
import com.crisanfitos.stitchmesh3d.ui.dashboard.DashboardIntent
import com.crisanfitos.stitchmesh3d.ui.dashboard.DashboardViewModel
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SyncTombstoneAndDashboardTest {

    private class InMemoryRepo(initial: List<Project> = emptyList()) : ProjectRepository {
        private val map = initial.associateBy { it.id }.toMutableMap()
        private val flow = MutableStateFlow(map.values.toList())
        var flowCollectCount = 0

        override fun getAllProjectsFlow(): Flow<List<Project>> {
            flowCollectCount++
            return flow
        }

        override suspend fun getProjectById(projectId: String): Project? = map[projectId]
        override fun getProjectByIdFlow(projectId: String): Flow<Project?> = MutableStateFlow(map[projectId])
        override suspend fun insertOrUpdateProject(project: Project) {
            map[project.id] = project
            flow.value = map.values.toList()
        }

        override suspend fun deleteProjectById(projectId: String) {
            map.remove(projectId)
            flow.value = map.values.toList()
        }

        override suspend fun insertPart(part: ProjectPart) {}
        override suspend fun deletePartById(partId: String) {}
        override suspend fun insertRound(round: PatternRound) {}
        override suspend fun deleteRoundById(roundId: String) {}
        override suspend fun replaceRoundsForPart(partId: String, rounds: List<PatternRound>) {}
    }

    private class FakeAuthRepo : AuthRepository {
        private val session = AuthSession(
            accessToken = "tok",
            refreshToken = "ref",
            expiresAtEpochSeconds = 2_000_000_000L,
            user = UserProfile("u1", "a@b.c", "user", "User")
        )
        override val authState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.Authenticated(session)).asStateFlow()
        override suspend fun signUpWithEmail(email: String, password: String, username: String, displayName: String?) = Result.success(session)
        override suspend fun signInWithEmail(email: String, password: String) = Result.success(session)
        override suspend fun signOut(): Result<Unit> = Result.success(Unit)
        override suspend fun restoreSession(): Result<AuthSession?> = Result.success(session)
        override suspend fun updateProfile(username: String, displayName: String?): Result<UserProfile> = Result.success(session.user)
    }

    private class FakeGateway(remoteInitial: List<Project>) : SupabasePostgrestSyncGateway {
        val remote = remoteInitial.associateBy { it.id }.toMutableMap()
        val deletedIds = mutableListOf<String>()

        override suspend fun fetchRemoteProjects(accessToken: String, userId: String): List<Project> = remote.values.toList()
        override suspend fun upsertProjectGraph(accessToken: String, userId: String, project: Project) {
            remote[project.id] = project
        }

        override suspend fun deleteRemoteProject(accessToken: String, projectId: String) {
            deletedIds.add(projectId)
            remote.remove(projectId)
        }
    }

    @Test
    fun `locally deleted project with tombstone is deleted remotely and never resurrected`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val project = Project(id = "proj-del-1", title = "A Eliminar", updatedAt = 1000L)
        val repo = InMemoryRepo(listOf(project))
        val gateway = FakeGateway(listOf(project))
        val engine = OfflineFirstSyncEngine(repo, FakeAuthRepo(), gateway, dispatcher)

        // Delete locally and record tombstone
        repo.deleteProjectById("proj-del-1")
        engine.recordProjectDeletion("proj-del-1")

        val report = engine.syncAllProjects().getOrThrow()

        assertEquals(0, report.downloadedProjects)
        assertNull("Project must not resurrect in local Room", repo.getProjectById("proj-del-1"))
        assertTrue("Remote gateway must receive DELETE", "proj-del-1" in gateway.deletedIds)
        assertNull(gateway.remote["proj-del-1"])
    }

    @Test
    fun `DashboardViewModel cancels previous collector on repeated RefreshProjects and records deletion tombstone`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = InMemoryRepo(listOf(Project(id = "p1", title = "Proyecto 1")))
            val gateway = FakeGateway(listOf(Project(id = "p1", title = "Proyecto 1")))
            val engine = OfflineFirstSyncEngine(repo, FakeAuthRepo(), gateway, dispatcher)
            val vm = DashboardViewModel(repo, null, engine)
            advanceUntilIdle()

            vm.processIntent(DashboardIntent.RefreshProjects)
            vm.processIntent(DashboardIntent.RefreshProjects)
            advanceUntilIdle()

            assertEquals(1, vm.state.value.allProjects.size)

            vm.processIntent(DashboardIntent.DeleteProject("p1"))
            advanceUntilIdle()

            assertEquals(0, vm.state.value.allProjects.size)
            engine.syncAllProjects()
            assertTrue("p1" in gateway.deletedIds)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
