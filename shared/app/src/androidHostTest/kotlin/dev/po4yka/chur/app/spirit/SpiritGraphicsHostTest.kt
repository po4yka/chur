package dev.po4yka.chur.app.spirit

import com.google.android.filament.Engine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpiritGraphicsHostTest {
    @Test
    fun legacySwiftShaderUsesVulkanOrThePoster() {
        val driver = SpiritGlDriver("Android Emulator OpenGL ES Translator (Google SwiftShader)",
            "OpenGL ES 3.0 (OpenGL ES 3.0 SwiftShader 4.0.0.1)", 256)
        assertEquals(Engine.Backend.VULKAN, driver.spiritBackend(vulkan11 = true))
        assertNull(driver.spiritBackend(vulkan11 = false))
    }

    @Test
    fun swiftShaderBehindAngleUsesVulkanWhenAvailable() {
        val driver = SpiritGlDriver("ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device))", "OpenGL ES 3.1", 256)
        assertEquals(Engine.Backend.VULKAN, driver.spiritBackend(vulkan11 = true))
        assertEquals(Engine.Backend.OPENGL, driver.spiritBackend(vulkan11 = false))
    }

    @Test
    fun otherDriversWithTheSameLimitKeepOpenGl() {
        val driver = SpiritGlDriver("Adreno", "OpenGL ES 3.1", 256)
        assertEquals(Engine.Backend.OPENGL, driver.spiritBackend(vulkan11 = true))
        assertEquals(Engine.Backend.OPENGL, driver.spiritBackend(vulkan11 = false))
    }
}
