package com.crisanfitos.stitchmesh3d.core.geometry

import com.crisanfitos.stitchmesh3d.core.engine.model.StitchType
import com.crisanfitos.stitchmesh3d.core.engine.model.TopologyFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoStitchCellMappingTest {

    private val all28RegisteredStitches: List<StitchType> = listOf(
        // Elementales (7)
        StitchType.Chain,
        StitchType.SlipStitch,
        StitchType.SingleCrochet,
        StitchType.HalfDoubleCrochet,
        StitchType.DoubleCrochet,
        StitchType.TrebleCrochet,
        StitchType.DoubleTrebleCrochet,
        // Aumentos (4)
        StitchType.Increase,
        StitchType.HdcIncrease,
        StitchType.DcIncrease,
        StitchType.TripleIncrease,
        // Disminuciones (5)
        StitchType.Decrease,
        StitchType.InvisibleDecrease,
        StitchType.HdcDecrease,
        StitchType.DcDecrease,
        StitchType.TripleDecrease,
        // Estructurales (2)
        StitchType.MagicRing(6),
        StitchType.Skip,
        // Relieve por poste (6)
        StitchType.FrontPostSingleCrochet,
        StitchType.FrontPostHalfDoubleCrochet,
        StitchType.FrontPostDoubleCrochet,
        StitchType.BackPostSingleCrochet,
        StitchType.BackPostHalfDoubleCrochet,
        StitchType.BackPostDoubleCrochet,
        // Relieve volumétrico 3D (4)
        StitchType.BobbleStitch,
        StitchType.PopcornStitch,
        StitchType.PuffStitch,
        StitchType.ReverseSingleCrochet
    )

    @Test
    fun `photo stitch atlas defines 16 unique non-overlapping 4x4 grid cells`() {
        val cells = PhotoStitchCell.entries
        assertEquals(16, cells.size)

        val coords = cells.map { it.col to it.row }.toSet()
        assertEquals(16, coords.size)

        for (cell in cells) {
            assertEquals(0.25f, cell.uMax - cell.uMin, 1e-5f)
            assertEquals(0.25f, cell.vMax - cell.vMin, 1e-5f)

            val uvMin = cell.mapLocalUv(0f, 0f)
            val uvMax = cell.mapLocalUv(1f, 1f)
            assertTrue(cell.containsUv(uvMin[0], uvMin[1]))
            assertTrue(cell.containsUv(uvMax[0], uvMax[1]))
            assertTrue(uvMin[0] > cell.uMin && uvMax[0] < cell.uMax)
            assertTrue(uvMin[1] > cell.vMin && uvMax[1] < cell.vMax)
        }
    }

    @Test
    fun `all 28 registered StitchTypes and BLO-FLO modifiers resolve to valid PhotoStitchCells`() {
        assertEquals(28, all28RegisteredStitches.size)
        for (stitch in all28RegisteredStitches) {
            val cell = PhotoStitchAtlas.resolveCell(stitch)
            assertTrue(cell.col in 0..3 && cell.row in 0..3)
        }

        assertEquals(PhotoStitchCell.SINGLE_CROCHET, PhotoStitchAtlas.resolveCell(StitchType.SingleCrochet))
        assertEquals(PhotoStitchCell.INCREASE, PhotoStitchAtlas.resolveCell(StitchType.Increase))
        assertEquals(PhotoStitchCell.DECREASE, PhotoStitchAtlas.resolveCell(StitchType.Decrease))
        assertEquals(PhotoStitchCell.DOUBLE_CROCHET, PhotoStitchAtlas.resolveCell(StitchType.DoubleCrochet))
        assertEquals(PhotoStitchCell.BOBBLE_PUFF_POPCORN, PhotoStitchAtlas.resolveCell(StitchType.BobbleStitch))
        assertEquals(
            PhotoStitchCell.BLO_RIB,
            PhotoStitchAtlas.resolveCell(StitchType.SingleCrochet.withTopology(TopologyFlag.BLO))
        )
        assertEquals(
            PhotoStitchCell.FLO_RIDGE,
            PhotoStitchAtlas.resolveCell(StitchType.SingleCrochet.withTopology(TopologyFlag.FLO))
        )
    }
}
