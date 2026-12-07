package com.crisanfitos.stitchmesh3d.ui.viewport.components

import com.crisanfitos.stitchmesh3d.ui.assembly.components.ASSEMBLY_REBUILD_DEBOUNCE_MS
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ViewportResourceLifecycleTest {

    @Test
    fun `assembly rebuild debounce window prevents per-pixel GLB rebuild while remaining responsive`() {
        assertTrue(ASSEMBLY_REBUILD_DEBOUNCE_MS in 32L..100L)
    }

    @Test
    fun `CrochetViewport3D does not use private field reflection and destroys Skybox in teardown`() {
        val file = File("src/main/java/com/crisanfitos/stitchmesh3d/ui/viewport/components/CrochetViewport3D.kt")
        if (file.exists()) {
            val source = file.readText()
            assertFalse("CrochetViewport3D must not use getDeclaredField reflection", source.contains("getDeclaredField"))
            assertTrue("CrochetViewport3D must destroy Skybox in teardown", source.contains("destroySkybox"))
        }
    }

    @Test
    fun `AssemblyViewport3D tracks and destroys Skybox, IndirectLight, lights and attaches onRelease`() {
        val file = File("src/main/java/com/crisanfitos/stitchmesh3d/ui/assembly/components/AssemblyViewport3D.kt")
        if (file.exists()) {
            val source = file.readText()
            assertTrue("AssemblyViewport3D must destroy Skybox", source.contains("destroySkybox"))
            assertTrue("AssemblyViewport3D must destroy IndirectLight", source.contains("destroyIndirectLight"))
            assertTrue("AssemblyViewport3D must destroy light entities", source.contains("EntityManager.get().destroy"))
            assertTrue("AssemblyViewport3D must pass onRelease to AndroidView", source.contains("onRelease ="))
        }
    }
}
