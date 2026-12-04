package dev.po4yka.chur.core.platformkeys

import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager.Authenticators
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PromptAuthenticatorsTest {

    @Test
    fun existing_keys_keep_their_enrollment_policy_after_the_setting_changes() {
        assertEquals(DeviceSlotPolicy.CONVENIENT, policyOfKey(29, 10, 0))
        assertEquals(DeviceSlotPolicy.STRICT, policyOfKey(29, -1, 0))
        assertEquals(
            DeviceSlotPolicy.CONVENIENT,
            policyOfKey(
                30,
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            ),
        )
        assertEquals(DeviceSlotPolicy.STRICT, policyOfKey(30, 0, KeyProperties.AUTH_BIOMETRIC_STRONG))
    }

    @Test
    fun the_convenient_prompt_takes_a_combination_the_library_accepts_on_the_floor_device() {
        assertEquals(
            Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL,
            allowedAuthenticators(DeviceSlotPolicy.CONVENIENT, 29),
        )
    }

    @Test
    fun the_convenient_prompt_takes_the_strong_class_where_the_library_accepts_it() {
        assertEquals(
            Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL,
            allowedAuthenticators(DeviceSlotPolicy.CONVENIENT, 30),
        )
    }

    @Test
    fun only_the_convenient_prompt_below_api_30_can_take_the_whole_screen() {
        assertTrue(promptTakesScreen(DeviceSlotPolicy.CONVENIENT, 29))
        assertFalse(promptTakesScreen(DeviceSlotPolicy.CONVENIENT, 30))
        assertFalse(promptTakesScreen(DeviceSlotPolicy.STRICT, 29))
        assertFalse(promptTakesScreen(DeviceSlotPolicy.STRICT, 30))
    }

    @Test
    fun the_strict_prompt_admits_no_device_credential_at_any_level() {
        assertEquals(
            Authenticators.BIOMETRIC_STRONG,
            allowedAuthenticators(DeviceSlotPolicy.STRICT, 29),
        )
        assertEquals(
            Authenticators.BIOMETRIC_STRONG,
            allowedAuthenticators(DeviceSlotPolicy.STRICT, 34),
        )
    }
}
