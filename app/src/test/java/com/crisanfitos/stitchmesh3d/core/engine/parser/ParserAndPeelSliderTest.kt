package com.crisanfitos.stitchmesh3d.core.engine.parser

import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceIntent
import com.crisanfitos.stitchmesh3d.ui.workspace.WorkspaceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class ParserAndPeelSliderTest {

    @Test
    fun `bracket group followed by comma and numbered stitch does not treat stitch count as multiplier`() {
        val result = CrochetParser.parse("[1 pb, 1 aum], 2 pb")

        assertTrue("Unexpected parse errors: ${result.errors}", result.isSuccess)
        val instances = result.ast!!.flatten()
        // [1 pb (c=1,p=1), 1 aum (c=1,p=2)] + 2 pb (c=2,p=2) => consumed=4, produced=5
        assertEquals(4, instances.sumOf { it.stitchType.consumedStitches })
        assertEquals(5, instances.sumOf { it.stitchType.producedStitches })
    }

    @Test
    fun `nested bracket groups with inner and outer multipliers parse with exact arithmetic`() {
        val result = CrochetParser.parse("[[1 pb, 1 aum] * 2, 1 pb] * 3")

        assertTrue("Unexpected parse errors: ${result.errors}", result.isSuccess)
        val instances = result.ast!!.flatten()
        // Inner [1 pb, 1 aum] * 2 => c=4, p=6; + 1 pb => c=5, p=7; * 3 => c=15, p=21
        assertEquals(15, instances.sumOf { it.stitchType.consumedStitches })
        assertEquals(21, instances.sumOf { it.stitchType.producedStitches })
    }

    @Test
    fun `WorkspaceViewModel SetPeelRound reduces generated 3D mesh vertex count`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val vm = WorkspaceViewModel(dispatcher, null, null)
            advanceUntilIdle()

            val fullMesh = vm.state.value.meshGeometry
            assertNotNull(fullMesh)
            val fullVertices = fullMesh!!.vertexCount

            vm.processIntent(WorkspaceIntent.SelectPeelRound(1))
            advanceUntilIdle()

            val peeledMesh = vm.state.value.meshGeometry
            assertNotNull(peeledMesh)
            assertTrue(
                "Expected peeled mesh vertices (${peeledMesh!!.vertexCount}) < full mesh vertices ($fullVertices)",
                peeledMesh.vertexCount < fullVertices
            )
        } finally {
            Dispatchers.resetMain()
        }
    }
}
