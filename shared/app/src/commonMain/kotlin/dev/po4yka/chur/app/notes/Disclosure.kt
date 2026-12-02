package dev.po4yka.chur.app.notes

import dev.po4yka.chur.app.PublicShell
import dev.po4yka.chur.app.publicshell.utilityText

/** Public storage is not encrypted and enters system backup. */
object Disclosure {
    private const val FIRST_WRITE = "Notes are not encrypted by this app. Anyone with this unlocked phone can read them. A system backup can include them."
    const val EMPTY_STATE = "Write something down."
    const val VAULT_ENTRY = "Private vault"

    fun storage(shell: PublicShell): String = when (shell) {
        PublicShell.NOTES -> utilityText(FIRST_WRITE, "Заметки не зашифрованы приложением. Их может читать любой, у кого есть доступ к разблокированному устройству. Заметки могут попасть в системную резервную копию.")
        PublicShell.CAMERA -> utilityText("Photos and videos are not encrypted by this app. A system backup can include them. They are saved in this app. Export to the system library only when you choose.", "Фото и видео не зашифрованы приложением и могут попасть в системную резервную копию. Они сохраняются внутри приложения. Экспорт в системную галерею выполняется только по вашему действию.")
        PublicShell.CALCULATOR -> utilityText("Calculation history is not encrypted by this app. A system backup can include it.", "История вычислений не зашифрована приложением и может попасть в системную резервную копию.")
        PublicShell.PET -> utilityText("Appearance settings and pet state are not encrypted by this app. A system backup can include them. The app keeps the current sleep state, any wake time, and the day of the latest visit.", "Настройки оформления и состояние питомца не зашифрованы приложением и могут попасть в системную резервную копию. Приложение запоминает, спит ли питомец, время пробуждения по таймеру и день последнего посещения.")
    }
}
