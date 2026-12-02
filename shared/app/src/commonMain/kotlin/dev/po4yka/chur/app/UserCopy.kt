package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.core.model.ChurStatus

/**
 * The sentence a user reads for a boundary failure, `docs/ERROR_MODEL.md`.
 *
 * "Layer mapping" puts user-facing copy in the feature layer, after the status
 * is stable, so this is the one place a [ChurStatus] becomes text. Each line
 * says what happened and the next step from the table's "User action" column,
 * in the voice of `DESIGN.md` §27, and never the code's own name: a name such
 * as `SOURCE_NOT_SEEKABLE` is a protocol field, not guidance. The copy is a
 * function of the status alone, so a feature that needs to know which status
 * it was branches on the status, never on this text ("Testing": localized copy
 * does not affect program flow).
 *
 * Every credential and slot failure reads the same. "Authentication errors"
 * makes their external result equivalent, `DESIGN.md` §14.1 forbids saying why
 * a candidate slot failed, and the test matrix of `security/DECOY_VAULT.md`
 * §11 wants error copy that no identity can tell apart.
 * [ChurStatus.KDF_MEMORY_UNAVAILABLE] keeps its own line: the memory floor is a
 * constant of the unlock procedure, identical for every identity (§5 of the
 * same document), and the user can act on it. An unrecognized code already arrives as
 * [ChurStatus.INTERNAL_FAILURE], because `ChurStatus.fromValue` folds it there.
 *
 * A fork or rollback verdict freezes only the device chain or shared history
 * it names, and everything else keeps syncing, `ROLLBACK_PROTECTION.md` §4, so
 * its line says what Chur does not apply, in the words of the Settings banner,
 * and never that sync stopped.
 *
 * [ChurStatus.MIGRATION_REQUIRED] asks for a newer Chur rather than a retry.
 * Opening or restoring a vault already runs every migration this build knows,
 * so the status reaches the app only for a format newer than the build, and
 * the migration the table's "run migration" names runs in the updated app.
 *
 * [ChurStatus.UNLOCK_DELAYED] is neutral: the count belongs to the whole
 * installation, `PASSWORD_PROFILE.md` §11, so the line names no identity and
 * reads the same whichever vault the next password opens.
 */
fun userCopy(status: ChurStatus): String = when (status) {
    ChurStatus.AUTHENTICATION_FAILED,
    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
    ChurStatus.PLATFORM_KEY_INVALIDATED,
    ChurStatus.RECOVERY_REQUIRED,
    -> utilityText(
        "Unable to unlock. Try again or use recovery.",
        "Не удалось открыть хранилище. Попробуйте ещё раз или используйте фразу восстановления.",
    )
    ChurStatus.VAULT_LOCKED,
    ChurStatus.SESSION_EXPIRED,
    -> utilityText("The vault locked. Unlock it to continue.", "Хранилище заблокировано. Разблокируйте его, чтобы продолжить.")
    ChurStatus.PROTECTED_DATA_UNAVAILABLE -> utilityText("Unlock your device, then try again.", "Разблокируйте устройство и попробуйте ещё раз.")
    ChurStatus.KDF_MEMORY_UNAVAILABLE -> utilityText(
        "Not enough free memory. Close other apps, then try again.",
        "Недостаточно оперативной памяти. Закройте другие приложения и попробуйте ещё раз.",
    )
    ChurStatus.UNLOCK_DELAYED -> utilityText(
        "Too many attempts. Wait a few minutes, then try again, or use recovery.",
        "Слишком много попыток. Подождите несколько минут или используйте фразу восстановления.",
    )
    ChurStatus.CANCELLED -> utilityText("Cancelled.", "Отменено.")
    ChurStatus.INVALID_INPUT -> utilityText("Chur could not use what was entered. Check it and try again.", "Проверьте введённые данные и попробуйте ещё раз.")
    ChurStatus.RESOURCE_LIMIT_EXCEEDED -> utilityText("This is larger than Chur supports. Choose another file.", "Размер превышает допустимый. Выберите другой файл.")
    ChurStatus.PERMISSION_DENIED -> utilityText(
        "Chur does not have access. Allow access or choose another file.",
        "У Чура нет доступа. Разрешите доступ или выберите другой файл.",
    )
    ChurStatus.NOT_FOUND -> utilityText(
        "This item is no longer available. Refresh and try again.",
        "Этот объект больше недоступен. Обновите список и попробуйте ещё раз.",
    )
    ChurStatus.CONFLICT -> utilityText(
        "This changed on another device. Refresh and try again.",
        "Объект изменён на другом устройстве. Обновите список и попробуйте ещё раз.",
    )
    ChurStatus.SYNC_CHAIN_FORK ->
        utilityText(
            "The other device sent changes that do not match what this device already accepted, " +
                "so Chur does not apply them.",
            "Другое устройство отправило изменения, которые расходятся с уже принятыми данными. " +
                "Чур не применил их.",
        )
    ChurStatus.SYNC_HEAD_ROLLBACK ->
        utilityText(
            "The other device sent older data than this device already accepted, so Chur does not apply it.",
            "Другое устройство отправило более старые данные. Чур не применил их.",
        )
    ChurStatus.UNSUPPORTED_VERSION,
    ChurStatus.UNSUPPORTED_SUITE,
    -> utilityText(
        "This version of Chur cannot open it. Update Chur or choose another file.",
        "Эта версия Чура не может открыть файл. Обновите приложение или выберите другой файл.",
    )
    ChurStatus.NON_CANONICAL_ENCODING -> utilityText(
        "This file is damaged or is not a Chur file. Choose another file.",
        "Файл повреждён или имеет другой формат. Выберите другой файл.",
    )
    ChurStatus.ABI_INCOMPATIBLE -> utilityText(
        "This copy of Chur is incomplete. Update or reinstall the app.",
        "Приложение установлено не полностью. Обновите или переустановите Чур.",
    )
    ChurStatus.MIGRATION_REQUIRED -> utilityText(
        "This vault needs a newer version of Chur. Update Chur, then try again.",
        "Для этого хранилища нужна новая версия Чура. Обновите приложение и попробуйте ещё раз.",
    )
    ChurStatus.MIGRATION_FAILED -> utilityText("The vault update did not finish. Try again.", "Обновление хранилища не завершено. Попробуйте ещё раз.")
    ChurStatus.VAULT_INCOMPLETE -> utilityText("The last change did not finish. Try again.", "Последнее изменение не завершено. Попробуйте ещё раз.")
    ChurStatus.VAULT_CORRUPT -> utilityText(
        "The vault could not be verified. Restore it from a backup.",
        "Не удалось проверить хранилище. Восстановите его из резервной копии.",
    )
    ChurStatus.OBJECT_INCOMPLETE -> utilityText("This item is incomplete. Import it again.", "Объект сохранён не полностью. Импортируйте его ещё раз.")
    ChurStatus.OBJECT_CORRUPT -> utilityText(
        "Item could not be verified. Restore it from a backup.",
        "Не удалось проверить объект. Восстановите его из резервной копии.",
    )
    ChurStatus.CATALOG_CORRUPT -> utilityText(
        "The library could not be verified. Restore it from a backup.",
        "Не удалось проверить библиотеку. Восстановите её из резервной копии.",
    )
    ChurStatus.IO_FAILURE -> utilityText(
        "Chur could not read or write storage. Free some space and try again.",
        "Ошибка чтения или записи. Освободите место и попробуйте ещё раз.",
    )
    ChurStatus.STORAGE_UNAVAILABLE -> utilityText(
        "Not enough storage. Free space or choose another location.",
        "Недостаточно места. Освободите место или выберите другое расположение.",
    )
    ChurStatus.SOURCE_NOT_SEEKABLE -> utilityText(
        "This file cannot be read directly. Copy it to the device first.",
        "Не удалось прочитать файл напрямую. Сначала скопируйте его на устройство.",
    )
    ChurStatus.SOURCE_DOWNLOAD_REQUIRED -> utilityText("Download this file in its app first, then try again.", "Скачайте файл в исходном приложении и попробуйте ещё раз.")
    ChurStatus.NETWORK_FAILURE -> utilityText("Cannot reach the server. Try again later.", "Сервер недоступен. Попробуйте позже.")
    ChurStatus.INTERNAL_FAILURE -> utilityText("Something went wrong. Try again.", "Произошла ошибка. Попробуйте ещё раз.")
}

/**
 * The sentence the recovery form shows for a refused phrase.
 *
 * `RECOVERY.md` §2.2 makes a word off the list and a failed checksum
 * [ChurStatus.INVALID_INPUT], checked before any slot is tried, and says
 * neither is an oracle: whoever holds the phrase can check both offline. So
 * the form says the words are wrong, which is the checksum feedback of
 * `DESIGN.md` §17.2. A phrase that passes the checksum and opens no slot is a
 * credential failure, and it reads the same as every other one, §14.1. The
 * unlock line of [userCopy] would send the user to the recovery phrase they
 * just entered, so this form has its own. Every other status reads as
 * [userCopy] has it.
 */
fun recoveryCopy(status: ChurStatus): String = when (status) {
    ChurStatus.INVALID_INPUT -> utilityText(
        "These words are not a valid recovery phrase. Check the spelling and the order.",
        "Неверная фраза восстановления. Проверьте написание и порядок слов.",
    )
    ChurStatus.AUTHENTICATION_FAILED,
    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
    ChurStatus.PLATFORM_KEY_INVALIDATED,
    ChurStatus.RECOVERY_REQUIRED,
    -> utilityText("That phrase did not open a vault.", "Эта фраза не открыла хранилище.")
    else -> userCopy(status)
}

/**
 * The sentence a refused device-slot enrollment shows.
 *
 * `DECOY_VAULT.md` §10 lets one identity hold a device slot, and Rust refuses a
 * second with [ChurStatus.PLATFORM_KEY_UNAVAILABLE]. A device with no enrolled
 * factor, or a factor the platform no longer accepts, reaches here with the
 * same status or with [ChurStatus.PLATFORM_KEY_INVALIDATED], so the three read
 * as one sentence and the refusal does not say that another identity exists.
 * The unlock line of [userCopy] would tell the user to unlock a vault that is
 * already open, so this sentence names no vault state and reads the same
 * whether the vault is open or locked. Every other status reads as [userCopy]
 * has it.
 */
fun deviceSlotCopy(status: ChurStatus): String = when (status) {
    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
    ChurStatus.PLATFORM_KEY_INVALIDATED,
    -> utilityText(
        "Device unlock is not available. Your password still works.",
        "Разблокировка средствами устройства недоступна. Вы можете ввести пароль.",
    )
    else -> userCopy(status)
}

/** Peer authentication is independent of the local vault password. */
fun peerCopy(status: ChurStatus): String = when (status) {
    ChurStatus.AUTHENTICATION_FAILED, ChurStatus.PERMISSION_DENIED ->
        utilityText(
            "Could not verify this device or invitation. Compare device fingerprints and use a new invitation.",
            "Не удалось проверить устройство или приглашение. Сверьте отпечатки устройств и создайте новое приглашение.",
        )
    ChurStatus.NETWORK_FAILURE ->
        utilityText(
            "Could not reach your other device. Keep both vaults open and check the direct network connection.",
            "Нет связи с другим устройством. Оставьте оба хранилища открытыми и проверьте прямое соединение.",
        )
    else -> userCopy(status)
}
