package dev.continoid.android

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

internal const val PHONE_NETWORK_FEATURE_KEY = "phone_network_draft1"

/**
 * The phone's active network and cellular signal, for the edition fields of `battery.update`
 * (docs/protocol.md). Read only to describe the connection in the Mac's device chip:
 *
 * - the network type comes from ConnectivityManager and needs no permission;
 * - the generation and signal come from TelephonyManager only while READ_PHONE_STATE is granted,
 *   and are omitted otherwise. Nothing here identifies a cell, a carrier or a subscriber.
 */
data class PhoneNetworkStatus(
    val network: String?,
    val networkGeneration: String?,
    val signalBars: Int?,
    val signalDbm: Int?,
)

object PhoneNetworkStatusReader {
    @SuppressLint("MissingPermission") // Guarded by the runtime permission check below.
    fun current(context: Context): PhoneNetworkStatus {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.activeNetwork?.let(connectivity::getNetworkCapabilities)
        val network = when {
            capabilities == null -> null
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
        if (network != "cellular") return PhoneNetworkStatus(network, null, null, null)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return PhoneNetworkStatus(network, null, null, null)
        }
        var generation: String? = null
        var bars: Int? = null
        var dbm: Int? = null
        runCatching {
            val telephony = context.getSystemService(TelephonyManager::class.java)
            @Suppress("DEPRECATION")
            generation = when (telephony?.dataNetworkType) {
                TelephonyManager.NETWORK_TYPE_NR -> "5g"
                TelephonyManager.NETWORK_TYPE_LTE -> "4g"
                TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_UMTS,
                TelephonyManager.NETWORK_TYPE_TD_SCDMA, TelephonyManager.NETWORK_TYPE_EVDO_0,
                TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B,
                TelephonyManager.NETWORK_TYPE_EHRPD -> "3g"
                TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS,
                TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_CDMA,
                TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_IDEN -> "2g"
                else -> null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signal = telephony?.signalStrength
                bars = signal?.level?.takeIf { it in 0..4 }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    dbm = signal?.cellSignalStrengths?.firstOrNull()?.dbm?.takeIf { it in -140..-40 }
                }
            }
        }
        return PhoneNetworkStatus(network, generation, bars, dbm)
    }
}
