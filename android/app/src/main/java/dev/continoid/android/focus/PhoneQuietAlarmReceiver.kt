package dev.continoid.android.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.continoid.android.ContinoidApplication

class PhoneQuietAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_EXPIRE) return
        val target = intent.getStringExtra(EXTRA_TARGET)?.let(QuietTarget::fromWire) ?: return
        val app = context.applicationContext as? ContinoidApplication ?: return
        app.pairing.phoneQuietExpired(target)
    }

    companion object {
        const val ACTION_EXPIRE = "dev.continoid.android.PHONE_QUIET_EXPIRE"
        const val EXTRA_TARGET = "target"
    }
}
