package dev.continoid.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/** Receives PackageInstaller session status for Continoid edition self-updates. Not exported. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val continoid = context.applicationContext as? ContinoidApplication ?: return
        if (!continoid.isPrimaryUser) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Only the system can deliver here (explicit, unexported receiver behind our PendingIntent);
                // the extra is Android's own install confirmation screen.
                val confirmation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                continoid.updater.onInstallNeedsConfirmation(confirmation)
            }
            PackageInstaller.STATUS_SUCCESS -> continoid.updater.onInstallFinished(null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> continoid.updater.onInstallFinished(UpdateError.CANCELLED)
            else -> continoid.updater.onInstallFinished(UpdateError.INSTALLER)
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "dev.continoid.android.UPDATE_INSTALL_STATUS"
    }
}
