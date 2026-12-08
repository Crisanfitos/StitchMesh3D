package com.crisanfitos.stitchmesh3d.core.geometry

import com.crisanfitos.stitchmesh3d.core.engine.model.StitchType
import com.crisanfitos.stitchmesh3d.core.engine.model.TopologyFlag

/**
 * Celdas del Atlas Fotográfico PBR 4x4 (16 celdas de 512x512 px -> textura total 2048x2048 px)
 * que cubre exhaustivamente los 28 [StitchType] y modificadores topológicos (`BLO`/`FLO`)
 * registrados en StitchMesh 3D (EPIC-23 / SM-107).
 */
enum class PhotoStitchCell(
    val col: Int,
    val row: Int,
    val displayName: String,
    val targetAspectWidthToHeight: Float,
    val reliefDepthFactor: Float
) {
    // Fila 0: Base Amigurumi (pb, aumentos y disminuciones)
    SINGLE_CROCHET(0, 0, "Punto Bajo (V/X amigurumi)", 1.0f, 1.0f),
    INCREASE(1, 0, "Aumento Simple (abanico 2V)", 1.6f, 1.05f),
    TRIPLE_INCREASE(2, 0, "Aumento Triple (abanico 3V)", 2.2f, 1.10f),
    DECREASE(3, 0, "Disminución (convergente A)", 1.0f, 1.0f),

    // Fila 1: Puntos medios, altos y cadeneta
    HALF_DOUBLE_CROCHET(0, 1, "Punto Medio Alto (pma)", 1.0f, 1.05f),
    DOUBLE_CROCHET(1, 1, "Punto Alto (pa / vareta)", 0.85f, 1.10f),
    TREBLE_CROCHET(2, 1, "Punto Alto Doble/Triple (pad/pat)", 0.70f, 1.15f),
    CHAIN_STITCH(3, 1, "Cadeneta (trenza abierta)", 1.0f, 0.85f),

    // Fila 2: Estructurales y modificadores BLO / FLO
    SLIP_STITCH(0, 2, "Punto Enano / Raso (pe)", 1.2f, 0.65f),
    MAGIC_RING(1, 2, "Anillo Mágico (rosetón polar)", 1.0f, 1.0f),
    BLO_RIB(2, 2, "Back Loop Only (costilla horizontal)", 1.0f, 1.15f),
    FLO_RIDGE(3, 2, "Front Loop Only (borde adelantado)", 1.0f, 1.15f),

    // Fila 3: Relieves por poste y volumétricos 3D
    FRONT_POST(0, 3, "Relieve Delantero (FPsc/FPhdc/FPdc)", 1.0f, 1.35f),
    BACK_POST(1, 3, "Relieve Trasero (BPsc/BPhdc/BPdc)", 1.0f, 0.75f),
    BOBBLE_PUFF_POPCORN(2, 3, "Relieve Volumétrico (Garbanzo/Palomita/Piña)", 1.2f, 1.85f),
    CRAB_REVERSE(3, 3, "Punto Cangrejo (cordón oblicuo)", 1.0f, 1.25f);

    val uMin: Float get() = col * PhotoStitchAtlas.CELL_UV_SPAN
    val vMin: Float get() = row * PhotoStitchAtlas.CELL_UV_SPAN
    val uMax: Float get() = (col + 1) * PhotoStitchAtlas.CELL_UV_SPAN
    val vMax: Float get() = (row + 1) * PhotoStitchAtlas.CELL_UV_SPAN

    /**
     * Proyecta coordenadas UV locales normalizadas `[0..1]` dentro de esta celda 4x4,
     * aplicando un margen interior (`inset = 0.012f`) para evitar sangrado bilinear en bordes.
     */
    fun mapLocalUv(localU: Float, localV: Float, inset: Float = DEFAULT_UV_INSET): FloatArray {
        val clampedU = localU.coerceIn(0f, 1f)
        val clampedV = localV.coerceIn(0f, 1f)
        val uSpan = (uMax - uMin) - 2f * inset
        val vSpan = (vMax - vMin) - 2f * inset
        return floatArrayOf(
            (uMin + inset) + clampedU * uSpan,
            (vMin + inset) + clampedV * vSpan
        )
    }

    fun containsUv(u: Float, v: Float, epsilon: Float = 1e-4f): Boolean {
        return u >= (uMin - epsilon) && u <= (uMax + epsilon) &&
            v >= (vMin - epsilon) && v <= (vMax + epsilon)
    }

    companion object {
        const val DEFAULT_UV_INSET = 0.012f
    }
}

/**
 * Especificación del Atlas Fotográfico PBR 4x4 (2048x2048 px) y resolutor exhaustivo
 * para todos los [StitchType] del motor de crochet de StitchMesh 3D (SM-107).
 */
object PhotoStitchAtlas {

    const val GRID_COLUMNS = 4
    const val GRID_ROWS = 4
    const val CELL_UV_SPAN = 1.0f / GRID_COLUMNS
    const val ATLAS_RESOLUTION_PX = 2048
    const val CELL_RESOLUTION_PX = ATLAS_RESOLUTION_PX / GRID_COLUMNS

    const val ASSET_ALBEDO_PATH = "stitch_textures/stitch_atlas_albedo.png"
    const val ASSET_NORMAL_PATH = "stitch_textures/stitch_atlas_normal.png"
    const val ASSET_ORM_PATH = "stitch_textures/stitch_atlas_orm.png"

    /**
     * Resuelve de forma determinista y exhaustiva la celda fotográfica 4x4
     * correspondiente a cualquier [StitchType] o [StitchType.ModifiedStitch].
     */
    fun resolveCell(stitchType: StitchType): PhotoStitchCell {
        return when (stitchType) {
            is StitchType.ModifiedStitch -> {
                when {
                    TopologyFlag.FRONT_POST in stitchType.flags -> PhotoStitchCell.FRONT_POST
                    TopologyFlag.BACK_POST in stitchType.flags -> PhotoStitchCell.BACK_POST
                    TopologyFlag.BLO in stitchType.flags -> PhotoStitchCell.BLO_RIB
                    TopologyFlag.FLO in stitchType.flags -> PhotoStitchCell.FLO_RIDGE
                    else -> resolveCell(stitchType.baseStitch)
                }
            }

            // Elementales (7)
            StitchType.SingleCrochet -> PhotoStitchCell.SINGLE_CROCHET
            StitchType.HalfDoubleCrochet -> PhotoStitchCell.HALF_DOUBLE_CROCHET
            StitchType.DoubleCrochet -> PhotoStitchCell.DOUBLE_CROCHET
            StitchType.TrebleCrochet,
            StitchType.DoubleTrebleCrochet -> PhotoStitchCell.TREBLE_CROCHET
            StitchType.Chain -> PhotoStitchCell.CHAIN_STITCH
            StitchType.SlipStitch -> PhotoStitchCell.SLIP_STITCH

            // Aumentos (4)
            StitchType.Increase -> PhotoStitchCell.INCREASE
            StitchType.HdcIncrease -> PhotoStitchCell.HALF_DOUBLE_CROCHET
            StitchType.DcIncrease -> PhotoStitchCell.DOUBLE_CROCHET
            StitchType.TripleIncrease -> PhotoStitchCell.TRIPLE_INCREASE

            // Disminuciones (5)
            StitchType.Decrease,
            StitchType.InvisibleDecrease,
            StitchType.TripleDecrease -> PhotoStitchCell.DECREASE
            StitchType.HdcDecrease -> PhotoStitchCell.HALF_DOUBLE_CROCHET
            StitchType.DcDecrease -> PhotoStitchCell.DOUBLE_CROCHET

            // Estructurales (2)
            is StitchType.MagicRing -> PhotoStitchCell.MAGIC_RING
            StitchType.Skip -> PhotoStitchCell.SLIP_STITCH

            // Relieves por poste (6)
            StitchType.FrontPostSingleCrochet,
            StitchType.FrontPostHalfDoubleCrochet,
            StitchType.FrontPostDoubleCrochet -> PhotoStitchCell.FRONT_POST

            StitchType.BackPostSingleCrochet,
            StitchType.BackPostHalfDoubleCrochet,
            StitchType.BackPostDoubleCrochet -> PhotoStitchCell.BACK_POST

            // Relieves volumétricos 3D (4)
            StitchType.BobbleStitch,
            StitchType.PopcornStitch,
            StitchType.PuffStitch -> PhotoStitchCell.BOBBLE_PUFF_POPCORN
            StitchType.ReverseSingleCrochet -> PhotoStitchCell.CRAB_REVERSE
        }
    }
}
