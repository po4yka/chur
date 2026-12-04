package dev.po4yka.chur.app.vault

import dev.po4yka.chur.ffi.withChurBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DecodeForDisplayIosTest {
    @Test
    fun an_original_is_decoded_upright_and_scaled_to_its_bound() {
        val image = assertNotNull(decode(ROTATED, 2_048))
        assertEquals(2 to 6, image.width to image.height)
        val pixel = IntArray(1).also { image.readPixels(it, 0, 0, 1, 1) }[0]
        assertEquals(0xFF, pixel ushr 24)
        val scaled = assertNotNull(decode(ROTATED, 3))
        assertEquals(1 to 3, scaled.width to scaled.height)
        assertNull(decode(ByteArray(64), 2_048))
    }

    @Test fun encoded_dimensions_are_checked_before_thumbnail_decode() {
        val oversized = ROTATED.copyOf()
        val frame = (0 until oversized.size - 8).first {
            oversized[it] == 0xff.toByte() && oversized[it + 1] == 0xc0.toByte()
        }
        oversized[frame + 5] = 0x7f; oversized[frame + 6] = 0xff.toByte()
        oversized[frame + 7] = 0x7f; oversized[frame + 8] = 0xff.toByte()
        assertNull(decode(oversized, 2_048))
        val unknown = ROTATED.copyOf()
        unknown[frame + 5] = 0; unknown[frame + 6] = 0
        unknown[frame + 7] = 0; unknown[frame + 8] = 0
        assertNull(decode(unknown, 2_048))
    }

    private fun decode(bytes: ByteArray, maxEdgePx: Int) = withChurBuffer(bytes.size) { buffer ->
        buffer.copyIn(bytes)
        decodeForDisplay(buffer, maxEdgePx)
    }

    private companion object {
        val ROTATED: ByteArray = (
            "ffd8ffe000104a46494600010100000100010000ffe100224578696600004d4d002a0000000800010112000300000001" +
                "0006000000000000ffdb004300100b0c0e0c0a100e0d0e1211101318281a181616183123251d283a333d3c3933383740" +
                "485c4e404457453738506d51575f626768673e4d71797064785c656763ffdb0043011112121815182f1a1a2f63423842" +
                "636363636363636363636363636363636363636363636363636363636363636363636363636363636363636363636363" +
                "6363ffc00011080002000603012200021101031101ffc4001500010100000000000000000000000000000005ffc40014" +
                "100100000000000000000000000000000000ffc4001501010100000000000000000000000000000406ffc40014110100" +
                "000000000000000000000000000000ffda000c03010002110311003f0096004a67ffd9"
            ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
