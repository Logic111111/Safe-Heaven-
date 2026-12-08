package lk.safeheaven.safety

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/** The phone's own fingerprint / face unlock, used instead of typing the Real PIN. */
object Biometric {
    fun available(ctx: Context): Boolean {
        val bm = ctx.getSystemService(BiometricManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= 30) {
            bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
    }

    /**
     * Shows the system fingerprint sheet. [onFallback] runs for "Use PIN", cancel, lockout or any error
     * (some phones refuse the sheet over the lock screen), so callers always keep the PIN pad as a way out.
     */
    fun prompt(ctx: Context, title: String, subtitle: String, onSuccess: () -> Unit, onFallback: () -> Unit) {
        val exec = ctx.mainExecutor
        runCatching {
            val b = BiometricPrompt.Builder(ctx).setTitle(title).setSubtitle(subtitle)
                .setNegativeButton(ctx.getString(lk.safeheaven.R.string.use_pin), exec) { _, _ -> onFallback() }
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            b.build().authenticate(
                CancellationSignal(), exec,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onFallback()
                },
            )
        }.onFailure { onFallback() }
    }
}
