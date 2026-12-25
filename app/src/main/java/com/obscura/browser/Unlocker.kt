package com.obscura.browser

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.security.GeneralSecurityException
import java.security.ProviderException

/** Asks for the fingerprint or screen lock before using the saved passwords. */
class Unlocker(private val activity: AppCompatActivity) {

    private var pending: Pair<() -> Unit, () -> Unit>? = null

    val isAsking: Boolean get() = pending != null

    private val launcher =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            finish(it.resultCode == AppCompatActivity.RESULT_OK)
        }

    fun ask(onCancel: () -> Unit = {}, action: () -> Unit) {
        if (isAsking) return
        val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isDeviceSecure) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.passwords)
                .setMessage(R.string.passwords_need_lock)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener { onCancel() }
                .show()
            return
        }
        pending = action to onCancel
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.passwords))
                .setSubtitle(activity.getString(R.string.passwords_unlock))
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                .build()
                .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = finish(true)
                    override fun onAuthenticationError(code: Int, message: CharSequence) = finish(false)
                })
        } else {
            @Suppress("DEPRECATION")
            launcher.launch(
                keyguard.createConfirmDeviceCredentialIntent(
                    activity.getString(R.string.passwords), activity.getString(R.string.passwords_unlock)
                )
            )
        }
    }

    private fun finish(unlocked: Boolean) {
        val (action, onCancel) = pending ?: return
        pending = null
        if (activity.isDestroyed) return
        if (!unlocked) {
            onCancel()
            return
        }
        try {
            action()
        } catch (e: VaultLostException) {
            offerReset(onCancel)
        } catch (e: GeneralSecurityException) {
            failed(onCancel)
        } catch (e: ProviderException) {
            // Failures inside the phone's keystore
            failed(onCancel)
        }
    }

    private fun failed(onDone: () -> Unit) {
        Toast.makeText(activity, R.string.passwords_failed, Toast.LENGTH_LONG).show()
        onDone()
    }

    /** Android destroys the key when the screen lock is removed: nobody can read them any more. */
    private fun offerReset(onDone: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.passwords_lost)
            .setMessage(R.string.passwords_lost_desc)
            .setPositiveButton(R.string.passwords_reset) { _, _ -> Vault(activity).reset() }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { onDone() }
            .show()
    }
}
