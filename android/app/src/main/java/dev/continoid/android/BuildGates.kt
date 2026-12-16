package dev.continoid.android

/**
 * Compile-time feature gates for Android builds (self-updater availability and SMS/Calls/Control flags).
 */
object BuildGates {
    val selfUpdate: Boolean get() = BuildConfig.UPDATE_FEED_BASE_URL.startsWith("https://")
    val sms: Boolean get() = BuildConfig.SMS_AVAILABLE

    /** READ_CONTACTS for the Calls window (Text messages uses it too, under [sms]). */
    val contacts: Boolean get() = BuildConfig.CONTACTS_AVAILABLE

    /** READ_CALL_LOG for the Calls window's recent calls. */
    val callLog: Boolean get() = BuildConfig.CALL_LOG_AVAILABLE

    /** A Mac controlling this phone through Continoid's accessibility service. */
    val phoneControl: Boolean get() = BuildConfig.PHONE_CONTROL_AVAILABLE

    /** False for a feature this build does not have, whatever the saved or synced setting says. */
    fun featureBuilt(feature: ContinoidFeature): Boolean = feature != ContinoidFeature.SMS || sms
}
