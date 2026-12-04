package dev.po4yka.chur.ffi

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.rawValue
import kotlinx.cinterop.usePinned
import platform.posix.memcpy
import platform.posix.memset_s

@OptIn(ExperimentalForeignApi::class)
actual class ChurBuffer actual constructor(capacity: Int) {
    internal val size: Int = capacity.also { require(it >= 0) { "the buffer capacity is negative" } }
    val pointer: CPointer<UByteVar> = nativeHeap.allocArray(maxOf(size, 1))

    actual val capacityBytes: Int get() = size

    actual fun copyOut(length: Int): ByteArray {
        val source = pointer
        require(length in 0..size) { "the copy exceeds the buffer" }
        val result = ByteArray(length)
        if (length > 0) result.usePinned { memcpy(it.addressOf(0), source, length.toULong()) }
        return result
    }

    actual fun copyIn(bytes: ByteArray) {
        val destination = pointer
        require(bytes.size <= size) { "the buffer is smaller than the bytes" }
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(destination, it.addressOf(0), bytes.size.toULong()) }
    }

    actual fun clear() {
        val destination = pointer
        if (size > 0) check(memset_s(destination, size.toULong(), 0, size.toULong()) == 0) {
            "the buffer could not be cleared"
        }
    }

    actual fun release() {
        nativeHeap.free(pointer.rawValue)
    }
}
