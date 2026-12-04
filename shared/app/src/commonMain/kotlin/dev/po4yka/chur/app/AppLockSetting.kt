package dev.po4yka.chur.app

class AppLockSetting(
    private val reader: () -> Boolean,
    private val writer: (Boolean) -> Unit,
) {
    fun read(): Boolean = reader()
    fun write(enabled: Boolean) = writer(enabled)

    companion object {
        fun unset(): AppLockSetting = AppLockSetting({ false }, {})
    }
}
