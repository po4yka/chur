package dev.po4yka.chur.imports

import dev.po4yka.chur.ffi.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaveformTest {

    @Test
    fun a_record_carries_its_count_and_its_duration() {
        val record = Waveform.record(183_000, ByteArray(512) { (it % 256).toByte() })
        assertEquals(Waveform.HEAD_LEN + 512, record.size)
        assertEquals(512, assertNotNull(Waveform.peaksOf(record)).size)
        assertEquals(183_000L, Waveform.durationMsOf(record))
    }

    @Test
    fun a_record_that_is_not_one_reads_as_nothing_rather_than_as_a_drawing() {
        assertNull(Waveform.peaksOf(ByteArray(4)))
        assertNull(Waveform.peaksOf(ByteArray(16)))
        val record = Waveform.record(1_000, ByteArray(8) { 1 })
        assertNull(Waveform.peaksOf(record.copyOf().also { it[0] = 2 }))
        assertNull(Waveform.peaksOf(record.copyOf().also { it[1] = 1 }))
        assertNull(Waveform.peaksOf(record + byteArrayOf(0)))
    }

    @Test
    fun the_loudest_sample_reaches_full_height_and_silence_stays_flat() {
        val loud = Waveform.Accumulator(expectedFrames = 8, buckets = 4)
        listOf<Short>(100, 200, 400, 800, 1_600, 3_200, 6_400, 12_800).forEach(loud::add)
        val peaks = assertNotNull(Waveform.peaksOf(loud.encode(1_000)))
        assertEquals(4, peaks.size)
        assertEquals(255.toByte(), peaks.last())
        assertTrue((peaks[0].toInt() and 0xff) < (peaks[3].toInt() and 0xff))

        val quiet = Waveform.Accumulator(expectedFrames = 4, buckets = 4)
        repeat(4) { quiet.add(0) }
        assertTrue(assertNotNull(Waveform.peaksOf(quiet.encode(500))).all { it == 0.toByte() })
    }

    @Test
    fun the_loudest_negative_sample_is_not_read_as_silence() {
        val accumulator = Waveform.Accumulator(expectedFrames = 2, buckets = 2)
        accumulator.add(Short.MIN_VALUE)
        accumulator.add(1)
        val peaks = assertNotNull(Waveform.peaksOf(accumulator.encode(100)))
        assertEquals(255.toByte(), peaks[0])
        assertEquals(0.toByte(), peaks[1])
    }

    @Test
    fun a_decoder_that_yields_more_frames_than_declared_does_not_overflow_a_bucket() {
        val accumulator = Waveform.Accumulator(expectedFrames = 4, buckets = 4)
        repeat(40) { accumulator.add((it * 100).toShort()) }
        val peaks = assertNotNull(Waveform.peaksOf(accumulator.encode(1_000)))
        assertEquals(4, peaks.size)
        assertEquals(40L, accumulator.sampleCount)
    }

    @Test
    fun little_endian_sample_blocks_fold_the_same_as_single_samples() {
        val block = Waveform.Accumulator(expectedFrames = 4, buckets = 2)
        block.addAll(byteArrayOf(0x00, 0x01, 0x00, 0x01, 0xff.toByte(), 0x7f, 0x00, 0x00))
        val singles = Waveform.Accumulator(expectedFrames = 4, buckets = 2)
        listOf<Short>(256, 256, 32_767, 0).forEach(singles::add)
        assertTrue(block.encode(10).contentEquals(singles.encode(10)))
    }

    @Test
    fun a_recording_of_unknown_length_produces_one_envelope_and_not_several() {
        val buckets = 8
        val accumulator = Waveform.Accumulator(expectedFrames = 0, buckets = buckets)
        val total = buckets * 40
        repeat(total) { index -> accumulator.add((index + 1).toShort()) }
        val peaks = assertNotNull(Waveform.peaksOf(accumulator.encode(0)))
            .map { it.toInt() and 0xff }
        assertEquals(buckets, peaks.size)

        val used = peaks.indexOfLast { it > 0 } + 1
        assertTrue(
            used >= buckets / 2,
            "widening the slice left only $used of $buckets buckets, below the stated floor",
        )
        assertEquals(255, peaks[used - 1], "the loudest sample is not in the last used bucket")
        for (index in 1 until used) {
            assertTrue(
                peaks[index] >= peaks[index - 1],
                "bucket $index is quieter than the one before it, so a later passage folded back",
            )
        }
        assertTrue(peaks.drop(used).all { it == 0 }, "a bucket past the recording is not empty")
    }

    @Test
    fun a_waveform_has_no_long_edge_and_audio_attempts_it_before_optional_artwork() {
        assertNull(MediaBounds.longEdge(StreamKind.AUDIO_WAVEFORM))
        assertEquals(
            listOf(StreamKind.AUDIO_WAVEFORM, StreamKind.THUMBNAIL, StreamKind.GRID_PREVIEW, StreamKind.SCREEN_PREVIEW),
            requiredDerivatives(
                ProbedMedia(MediaBounds.CLASS_AUDIO, 0, 0, 183_000, "audio/mp4"),
            ),
        )
        assertEquals(
            listOf(StreamKind.THUMBNAIL, StreamKind.VIDEO_POSTER),
            requiredDerivatives(
                ProbedMedia(MediaBounds.CLASS_VIDEO, 1_920, 1_080, 8_000, "video/mp4"),
            ),
        )
    }
}
