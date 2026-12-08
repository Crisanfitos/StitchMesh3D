package com.crisanfitos.stitchmesh3d.core.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoStitchAssetIntegrityTest {

    @Test
    fun `photographic PBR stitch atlas PNG assets exist with 2048x2048 resolution and valid headers`() {
        val bundle = PhotoStitchAssetLoader.getOrNull()
        assertNotNull("Deben existir los 3 mapas PNG en assets/stitch_textures/", bundle)
        assertTrue(bundle!!.isPhotographic)

        for ((name, bytes) in listOf(
            "albedo" to bundle.albedoPng,
            "normal" to bundle.normalPng,
            "orm" to bundle.ormPng
        )) {
            assertTrue("PNG inválido para $name", PhotoStitchAssetLoader.isValidPng(bytes))
            val dims = PhotoStitchAssetLoader.readPngDimensions(bytes)
            assertNotNull("No se pudo leer cabecera IHDR de $name", dims)
            assertEquals("Ancho esperado 2048px para $name", PhotoStitchAtlas.ATLAS_RESOLUTION_PX, dims!!.first)
            assertEquals("Alto esperado 2048px para $name", PhotoStitchAtlas.ATLAS_RESOLUTION_PX, dims.second)
            assertTrue("El PNG $name no debe estar vacío (>10 KB)", bytes.size > 10_000)
        }
    }
}
