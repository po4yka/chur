package dev.po4yka.chur.ffi

class RuntimeHandle internal constructor(internal val raw: Long) {
    companion object {
        val None = RuntimeHandle(0L)
    }
}

class CreationHandle internal constructor(internal val raw: Long) {
    companion object {
        val None = CreationHandle(0L)
    }
}

class SessionHandle internal constructor(internal val raw: Long) {
    companion object {
        val None = SessionHandle(0L)
    }
}

class OperationHandle internal constructor(internal val raw: Long)

class ReaderHandle internal constructor(internal val raw: Long) {
    companion object {
        val None = ReaderHandle(0L)
    }
}
