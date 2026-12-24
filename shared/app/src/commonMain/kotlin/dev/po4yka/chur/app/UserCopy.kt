package dev.po4yka.chur.app

import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.core.model.ChurStatus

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
            "The other device sent older data than this device already accepted, so Chur does not apply it. " +
                "If this repeats, keep one device. Set up the other one again from a backup of the kept device, then pair it.",
            "Другое устройство отправило более старые данные. Чур не применил их. " +
                "Если это повторяется, оставьте одно устройство. Настройте другое заново из резервной копии " +
                "оставленного, затем выполните сопряжение.",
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

fun deletionCopy(status: ChurStatus): String = when (status) {
    ChurStatus.RECOVERY_REQUIRED -> utilityText(
        "This device cannot delete permanently yet. A vault restored from a backup needs approval from another device first.",
        "Это устройство пока не может удалять безвозвратно. Хранилище, восстановленное из резервной копии, сначала должно получить подтверждение другого устройства.",
    )
    else -> userCopy(status)
}

fun deviceSlotCopy(status: ChurStatus): String = when (status) {
    ChurStatus.PLATFORM_KEY_UNAVAILABLE,
    ChurStatus.PLATFORM_KEY_INVALIDATED,
    -> utilityText(
        "Device unlock is not available. Your password still works.",
        "Разблокировка средствами устройства недоступна. Вы можете ввести пароль.",
    )
    else -> userCopy(status)
}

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
