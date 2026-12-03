package com.hazia.medicall

import android.hardware.biometrics.BiometricPrompt
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the lock screen hears when the fingerprint prompt ends with an error (SPEC:R11). */
@RunWith(RobolectricTestRunner::class)
class BiometricGateTest {
    private val heard = mutableListOf<String>()

    @Test
    fun aClosedPromptSaysNothing_SPEC_R11() {
        // The app closed it on stop, or asked again; the person went back or tapped outside.
        BiometricGate.onError(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "Fingerprint operation canceled.") { heard += it }
        BiometricGate.onError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Fingerprint operation canceled by user.") { heard += it }
        assertEquals(emptyList<String>(), heard)
    }

    @Test
    fun aRealFailureIsSaid_SPEC_R11() {
        BiometricGate.onError(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, "Too many attempts. Try again later.") { heard += it }
        assertEquals(listOf("Too many attempts. Try again later."), heard)
    }
}
