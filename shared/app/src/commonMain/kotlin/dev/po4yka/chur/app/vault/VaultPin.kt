package dev.po4yka.chur.app.vault

internal fun isValidVaultPin(pin: String): Boolean =
    pin.length in 12..20 && pin.all { it in '0'..'9' }

internal const val NEW_PASSWORD_MIN_CHARACTERS = 12

internal fun isAcceptableNewPassword(password: String): Boolean =
    isValidVaultPin(password) || codePoints(password) >= NEW_PASSWORD_MIN_CHARACTERS

private fun codePoints(text: String): Int = text.length - text.count { it.isLowSurrogate() }
