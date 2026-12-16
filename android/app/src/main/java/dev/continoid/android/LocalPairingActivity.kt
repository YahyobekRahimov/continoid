package dev.continoid.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import dev.continoid.android.ui.theme.ContinoidTheme
import java.util.UUID

/** A browser QR link starts the ordinary LAN pairing only after the person approves. */
class LocalPairingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = LocalPairingTarget.decode(intent.data)
        val app = application as ContinoidApplication
        if (target == null || !app.isPrimaryUser || intent.action != Intent.ACTION_VIEW) {
            finish()
            return
        }
        setContent {
            ContinoidTheme {
                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text(stringResource(R.string.local_pair_title)) },
                    text = { Text(stringResource(R.string.local_pair_detail, target.address)) },
                    confirmButton = {
                        TextButton(onClick = {
                            app.enableContinoid()
                            app.pairing.pair(target.address, target.port, target.address, target.device)
                            startActivity(Intent(this, MainActivity::class.java))
                            finish()
                        }) { Text(stringResource(R.string.local_pair_start)) }
                    },
                    dismissButton = { TextButton(onClick = ::finish) { Text(stringResource(android.R.string.cancel)) } },
                )
            }
        }
    }
}

internal data class LocalPairingTarget(val address: String, val port: Int, val device: String) {
    companion object {
        fun decode(uri: Uri?): LocalPairingTarget? {
            if (uri?.scheme != "continoid" || uri.authority != "lan-pair") return null
            val host = uri.getQueryParameter("host") ?: return null
            val ip = host.split('.').map { it.toIntOrNull() ?: return null }
            if (ip.size != 4 || ip.any { it !in 0..255 } || host != ip.joinToString(".")) return null
            val local = ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) || (ip[0] == 192 && ip[1] == 168)
            if (!local) return null
            val port = uri.getQueryParameter("port")?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
            val device = uri.getQueryParameter("device") ?: return null
            if (runCatching { UUID.fromString(device).toString() }.getOrNull() != device.lowercase()) return null
            return LocalPairingTarget(host, port, device.lowercase())
        }
    }
}
