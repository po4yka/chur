package dev.po4yka.chur.app

object SettingText {
    const val STRICT = "strict"

    const val CONVENIENT = "convenient"

    const val WHOLE_APP = "whole-app"

    const val VAULT_ONLY = "vault-only"

    fun strictPolicy(text: String?): Boolean = when (text?.trim()) {
        null, CONVENIENT -> false
        else -> true
    }

    fun wholeAppLock(text: String?): Boolean = when (text?.trim()) {
        null, VAULT_ONLY -> false
        else -> true
    }

    fun policyWord(strict: Boolean): String = if (strict) STRICT else CONVENIENT

    fun appLockWord(wholeApp: Boolean): String = if (wholeApp) WHOLE_APP else VAULT_ONLY
}
