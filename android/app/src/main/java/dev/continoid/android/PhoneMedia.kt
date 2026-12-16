package dev.continoid.android

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * What is playing on the phone, for the Mac's panel (`phone_media_draft1`, docs/protocol.md).
 * Shared strict vectors: `protocol/test-vectors/phone-media-v1.json`.
 *
 * The phone reads its current media session through the notification listener it already has, the same
 * public route call-media uses. Only the title, artist, album, app label and transport actions cross;
 * no audio, package name or listening history.
 */
const val PHONE_MEDIA_FEATURE_KEY = "phone_media_draft1"
const val PHONE_MEDIA_DETAILS_KEY = "phone_media_details_draft1"
object PhoneMediaKinds {
    const val STATE = "media.remote_state"
    const val COMMAND = "media.remote_command"
    const val SEEK = "media.remote_seek"
}

private val PHONE_MEDIA_COMMANDS = setOf("play", "pause", "toggle", "next", "previous")
private const val MAX_POSITION_MS = 604_800_000L

data class PhoneMediaSnapshot(
    val title: String,
    val artist: String,
    val album: String,
    val player: String,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val canPlay: Boolean,
    val canPause: Boolean,
    val canNext: Boolean,
    val canPrevious: Boolean,
    val canSeek: Boolean = false,
    val artwork: String? = null,
) {
    fun toJson(details: Boolean = false): JSONObject = JSONObject()
        .put("version", 1)
        .put("active", true)
        .put("player", boundedPhoneText(player, 64))
        .put("title", boundedPhoneText(title, 256))
        .put("artist", boundedPhoneText(artist, 256))
        .put("album", boundedPhoneText(album, 256))
        .put("playing", playing)
        .put("position", positionMs.coerceIn(0L, MAX_POSITION_MS))
        .put("duration", durationMs.coerceIn(0L, MAX_POSITION_MS))
        .put("canPlay", canPlay)
        .put("canPause", canPause)
        .put("canNext", canNext)
        .put("canPrevious", canPrevious)
        .apply {
            if (details) {
                put("canSeek", canSeek)
                artwork?.let { put("artwork", it) }
            }
        }

    companion object {
        fun inactiveJson(): JSONObject = JSONObject().put("version", 1).put("active", false)
    }
}

/** One `media.remote_state` payload, as both clients read it (the phone also checks what it sends). */
data class PhoneMediaState(
    val active: Boolean,
    val player: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val canPlay: Boolean = false,
    val canPause: Boolean = false,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
) {
    companion object {
        fun decode(data: ByteArray): PhoneMediaState? {
            if (data.size > 8192) return null
            val payload = strictJsonObjectNoDuplicates(data) ?: return null
            if (jsonInteger(payload.opt("version")) != 1L) return null
            val active = payload.opt("active") as? Boolean ?: return null
            if (!active) {
                if (!payload.keys().asSequence().all { it == "version" || it == "active" }) return null
                return PhoneMediaState(false)
            }
            val expectedKeys = setOf(
                "version", "active", "player", "title", "artist", "album", "playing", "position", "duration",
                "canPlay", "canPause", "canNext", "canPrevious",
            )
            if (payload.keys().asSequence().toSet() != expectedKeys) return null
            val player = payload.opt("player") as? String ?: return null
            val title = payload.opt("title") as? String ?: return null
            val artist = payload.opt("artist") as? String ?: return null
            val album = payload.opt("album") as? String ?: return null
            if (player.toByteArray().size > 64 || title.toByteArray().size > 256 ||
                artist.toByteArray().size > 256 || album.toByteArray().size > 256
            ) return null
            if (title.isBlank()) return null
            val playing = payload.opt("playing") as? Boolean ?: return null
            val position = jsonInteger(payload.opt("position"))?.takeIf { it in 0..MAX_POSITION_MS } ?: return null
            val duration = jsonInteger(payload.opt("duration"))?.takeIf { it in 0..MAX_POSITION_MS } ?: return null
            return PhoneMediaState(
                active = true,
                player = player,
                title = title,
                artist = artist,
                album = album,
                playing = playing,
                positionMs = position,
                durationMs = duration,
                canPlay = payload.opt("canPlay") as? Boolean ?: return null,
                canPause = payload.opt("canPause") as? Boolean ?: return null,
                canNext = payload.opt("canNext") as? Boolean ?: return null,
                canPrevious = payload.opt("canPrevious") as? Boolean ?: return null,
            )
        }
    }
}

/** One `media.remote_command` payload, or null when it is malformed or unknown, as both clients read it. */
fun decodePhoneMediaCommand(data: ByteArray): String? {
    if (data.size > 512) return null
    val payload = strictJsonObjectNoDuplicates(data) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L) return null
    if (payload.keys().asSequence().toSet() != setOf("version", "command")) return null
    val command = payload.opt("command") as? String ?: return null
    return command.takeIf { it in PHONE_MEDIA_COMMANDS }
}


internal fun decodePhoneMediaSeek(data: ByteArray): Long? {
    if (data.size > 512) return null
    val payload = strictJsonObjectNoDuplicates(data) ?: return null
    if (jsonInteger(payload.opt("version")) != 1L || payload.keys().asSequence().toSet() != setOf("version", "position")) return null
    return jsonInteger(payload.opt("position"))?.takeIf { it in 0..MAX_POSITION_MS }
}

/**
 * Follows the phone's active media session. Call [start] once; it never asks for a permission, because
 * the enabled notification listener already lets it read active sessions.
 */
class PhoneMediaWatcher(
    context: Context,
    private val handler: Handler = Handler(Looper.getMainLooper()),
    private val onState: (PhoneMediaSnapshot?) -> Unit,
) {
    private val context = context.applicationContext
    private val sessions = this.context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(this.context, ContinoidNotificationListenerService::class.java)
    private var controller: MediaController? = null
    private var observing = false
    private var last: PhoneMediaSnapshot? = null

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { rescan() }
        override fun onMetadataChanged(metadata: MediaMetadata?) { emit() }
        override fun onSessionDestroyed() { rescan() }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        select(controllers.orEmpty())
    }

    /** The listener may connect after the app starts, or be temporarily disconnected by Android. */
    fun rescan() {
        val manager = sessions ?: return
        val active = runCatching { manager.getActiveSessions(listener) }.getOrElse {
            listenerDisconnected()
            return
        }
        if (!observing) {
            observing = runCatching {
                manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            }.isSuccess
        }
        select(active)
    }

    fun listenerDisconnected() {
        if (observing) {
            runCatching { sessions?.removeOnActiveSessionsChangedListener(sessionsListener) }
            observing = false
        }
        select(emptyList())
    }

    fun current(): PhoneMediaSnapshot? = last

    /** One transport action on the current session. */
    fun command(command: String): Boolean {
        val controls = controller?.transportControls ?: return false
        val state = controller?.playbackState ?: return false
        val playing = state.state == PlaybackState.STATE_PLAYING
        val canPlay = state.actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L
        val canPause = state.actions and (PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) != 0L
        return runCatching {
            when (command) {
                "play" -> if (canPlay) { controls.play(); true } else false
                "pause" -> if (canPause) { controls.pause(); true } else false
                "toggle" -> if (playing && canPause) { controls.pause(); true } else if (!playing && canPlay) { controls.play(); true } else false
                "next" -> if (state.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) { controls.skipToNext(); true } else false
                "previous" -> if (state.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) { controls.skipToPrevious(); true } else false
                else -> false
            }
        }.getOrDefault(false)
    }

    fun seek(position: Long) {
        val current = controller ?: return
        val state = current.playbackState ?: return
        val duration = current.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: return
        if (position !in 0..duration || state.actions and PlaybackState.ACTION_SEEK_TO == 0L) return
        runCatching { current.transportControls.seekTo(position) }
    }

    private var artworkKey: Bitmap? = null
    private var artworkValue: String? = null

    private fun artwork(metadata: MediaMetadata): String? {
        val bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (bitmap === artworkKey) return artworkValue
        artworkKey = bitmap
        artworkValue = bitmap?.let { smallPhonePhoto(it, edge = 96, maxBase64 = 5_500) }
        return artworkValue
    }

    private fun select(controllers: List<MediaController>) {
        val chosen = controllers
            .filter { it.packageName != context.packageName &&
                it.playbackState?.state in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED) }
            .filter { session ->
                val usage = session.playbackInfo?.audioAttributes?.usage
                usage == null || usage == android.media.AudioAttributes.USAGE_MEDIA || usage == android.media.AudioAttributes.USAGE_GAME
            }
            .maxByOrNull { controller ->
                val state = controller.playbackState
                when (state?.state) {
                    PlaybackState.STATE_PLAYING -> 3
                    PlaybackState.STATE_PAUSED -> 2
                    PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE -> 0
                    else -> 1
                }
            }
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = chosen
            chosen?.registerCallback(callback, handler)
        }
        emit()
    }

    private fun emit() {
        val snapshot = controller?.let(::snapshot)
        if (snapshot == null) {
            artworkKey = null
            artworkValue = null
        }
        if (snapshot == last) return
        last = snapshot
        onState(snapshot)
    }

    private fun snapshot(controller: MediaController): PhoneMediaSnapshot? {
        val metadata = controller.metadata ?: return null
        val title = (metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)).orEmpty().trim()
        if (title.isEmpty()) return null
        val state = controller.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val actions = state?.actions ?: 0L
        val player = runCatching {
            val info = context.packageManager.getApplicationInfo(controller.packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault("")
        return PhoneMediaSnapshot(
            title = title,
            artist = (metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty().trim(),
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty().trim(),
            player = player,
            playing = playing,
            positionMs = state?.position?.takeIf { it >= 0 } ?: 0L,
            durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 } ?: 0L,
            canPlay = actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L,
            canPause = actions and (PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) != 0L,
            canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L,
            artwork = artwork(metadata),
        )
    }
}
