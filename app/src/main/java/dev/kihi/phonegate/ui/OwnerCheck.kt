package dev.kihi.phonegate.ui

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/** Asks for the owner's fingerprint, with the phone's PIN as the fallback. */
class OwnerCheck @Inject constructor(private val guard: ScreenGuard) {
    /** [onResult] gets null on success, or the reason it failed. It is called exactly once. */
    fun ask(activity: Activity, title: String, onResult: (String?) -> Unit) {
        val finished = AtomicBoolean()
        fun finish(problem: String?) {
            if (!finished.compareAndSet(false, true)) return
            guard.ownerCheckEnded()
            onResult(problem)
        }
        guard.ownerCheckStarted()
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = finish(null)
            override fun onAuthenticationError(code: Int, message: CharSequence?) = finish(message?.toString() ?: "Not confirmed.")
        }
        try {
            BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .build()
                .authenticate(CancellationSignal(), activity.mainExecutor, callback)
        } catch (e: RuntimeException) {
            finish(e.message ?: "Could not ask for your fingerprint.")
        }
    }
}
