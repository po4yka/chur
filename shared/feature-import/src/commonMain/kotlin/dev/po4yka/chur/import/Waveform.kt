package dev.po4yka.chur.imports

object Waveform {

    const val VERSION: Byte = 0x01

    const val HEAD_LEN = 8

    const val BUCKETS_MAX = 4_096

    const val BUCKETS = 512

    class Accumulator(private val expectedFrames: Long, private val buckets: Int = BUCKETS) {
        init {
            require(buckets in 1..BUCKETS_MAX) { "a waveform carries 1 to $BUCKETS_MAX buckets" }
        }

        private val peaks = IntArray(buckets)
        private var frames = 0L

        private var scale = 1L

        fun add(sample: Short) {
            val index = bucketOf(frames)
            val magnitude = if (sample < 0) -sample.toInt() else sample.toInt()
            if (magnitude > peaks[index]) peaks[index] = magnitude
            frames++
        }

        fun addAll(pcm: ByteArray, length: Int = pcm.size) {
            var offset = 0
            while (offset + 1 < length) {
                val low = pcm[offset].toInt() and 0xff
                val high = pcm[offset + 1].toInt()
                add(((high shl 8) or low).toShort())
                offset += 2
            }
        }

        private fun bucketOf(frame: Long): Int {
            if (expectedFrames > 0) {
                val index = frame * buckets / expectedFrames
                return index.coerceIn(0L, (buckets - 1).toLong()).toInt()
            }
            while (frame / scale >= buckets) {
                halve()
            }
            return (frame / scale).toInt()
        }

        private fun halve() {
            for (index in 0 until buckets / 2) {
                peaks[index] = maxOf(peaks[index * 2], peaks[index * 2 + 1])
            }
            for (index in buckets / 2 until buckets) {
                peaks[index] = 0
            }
            scale *= 2
        }

        val sampleCount: Long get() = frames

        fun encode(durationMs: Long): ByteArray {
            val loudest = peaks.max()
            val scaled = ByteArray(buckets)
            if (loudest > 0) {
                for (index in 0 until buckets) {
                    scaled[index] = (peaks[index] * 255 / loudest).toByte()
                }
            }
            return record(durationMs, scaled)
        }
    }

    fun record(durationMs: Long, peaks: ByteArray): ByteArray {
        require(peaks.isNotEmpty() && peaks.size <= BUCKETS_MAX) {
            "a waveform carries 1 to $BUCKETS_MAX buckets"
        }
        require(durationMs in 0..MediaBounds.DURATION_MS_MAX) {
            "a waveform's duration is inside the four-hour bound of §12"
        }
        val out = ByteArray(HEAD_LEN + peaks.size)
        out[0] = VERSION
        out[1] = 0
        out[2] = ((peaks.size shr 8) and 0xff).toByte()
        out[3] = (peaks.size and 0xff).toByte()
        out[4] = ((durationMs shr 24) and 0xff).toByte()
        out[5] = ((durationMs shr 16) and 0xff).toByte()
        out[6] = ((durationMs shr 8) and 0xff).toByte()
        out[7] = (durationMs and 0xff).toByte()
        peaks.copyInto(out, HEAD_LEN)
        return out
    }

    fun peaksOf(record: ByteArray): ByteArray? {
        if (record.size < HEAD_LEN || record[0] != VERSION || record[1] != 0.toByte()) return null
        val count = ((record[2].toInt() and 0xff) shl 8) or (record[3].toInt() and 0xff)
        if (record.size != HEAD_LEN + count || count == 0) return null
        return record.copyOfRange(HEAD_LEN, record.size)
    }

    fun durationMsOf(record: ByteArray): Long? {
        if (peaksOf(record) == null) return null
        return ((record[4].toLong() and 0xff) shl 24) or
            ((record[5].toLong() and 0xff) shl 16) or
            ((record[6].toLong() and 0xff) shl 8) or
            (record[7].toLong() and 0xff)
    }
}
