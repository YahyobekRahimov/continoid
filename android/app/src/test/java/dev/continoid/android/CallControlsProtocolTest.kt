package dev.continoid.android

import dev.continoid.android.dialer.DialerButton
import dev.continoid.android.dialer.dialerButton
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControlsProtocolTest {
    @Test fun dialerButtonsUseLabelsAndKnownResourceIdsWithoutMatchingOtherText() {
        assertEquals(DialerButton.SPEAKER, dialerButton("Speaker, off", null, null))
        assertEquals(DialerButton.AUDIO, dialerButton("Audio output, Bluetooth", null, null))
        assertEquals(DialerButton.AUDIO, dialerButton(null, null, "com.google.android.dialer:id/incall_audio_button"))
        assertEquals(DialerButton.SPEAKER, dialerButton(null, null, "com.samsung.android.incallui:id/toggle_speaker"))
        assertEquals(DialerButton.RECORD, dialerButton(null, "Record call", null))
        assertEquals(DialerButton.STOP_RECORD, dialerButton(null, "Stop recording", null))
        assertEquals(DialerButton.MORE, dialerButton("More options", null, null))
        assertNull(dialerButton(null, "View call recording history", null))
    }

    @Test fun dialerControlsAreOptionalAndRespectTheExistingPacketBudget() {
        val standard = listOf(CallControlItem("audio:speaker", CallControlRole.SPEAKER, "Speaker"))
        val extras = (0..20).map { CallControlItem("dialer:option$it", CallControlRole.OTHER, "Д".repeat(64)) }
        val snapshot = CallControlsSnapshot("a".repeat(512), CallControlCallType.ONGOING, standard, extras)
        val encoded = snapshot.toJson().toString().toByteArray()
        assertTrue(encoded.size <= CallControlsLimits.CONTROLS_MAX_BYTES)
        val decoded = decodeCallControlsSnapshot(encoded)!!
        assertEquals(standard, decoded.controls)
        assertTrue(decoded.dialerControls.isNotEmpty())
        assertEquals(extras.take(decoded.dialerControls.size), decoded.dialerControls)
    }

    private val root = File(System.getProperty("continoid.repoRoot") ?: "../..")
    private val vectors = JSONObject(File(root, "protocol/test-vectors/call-controls-v1.json").readText())

    private fun vectorBytes(entry: JSONObject): ByteArray = when {
        entry.has("plaintextString") -> entry.getString("plaintextString").toByteArray(Charsets.UTF_8)
        else -> entry.getJSONObject("plaintext").toString().toByteArray(Charsets.UTF_8)
    }

    @Test fun controlsVectorsMatchContract() {
        val list = vectors.getJSONArray("controls")
        assertTrue(list.length() >= 20)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val bytes = vectorBytes(entry)
            val expect = entry.opt("expect")
            val decoded = decodeCallControlsSnapshot(bytes)
            if (expect == "reject") {
                assertNull("controls vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("controls vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getString("notificationId"), decoded.notificationId)
                assertEquals(name, expected.getString("callType"), decoded.callType.wire)
                val expectedControls = expected.getJSONArray("controls")
                assertEquals(name, expectedControls.length(), decoded.controls.size)
                for (j in 0 until expectedControls.length()) {
                    val ec = expectedControls.getJSONObject(j)
                    val dc = decoded.controls[j]
                    assertEquals("$name[$j].id", ec.getString("id"), dc.id)
                    assertEquals("$name[$j].role", ec.getString("role"), dc.role.wire)
                    assertEquals("$name[$j].title", ec.getString("title"), dc.title)
                    val expectedActive = if (ec.isNull("active")) null else ec.getBoolean("active")
                    assertEquals("$name[$j].active", expectedActive, dc.active)
                    assertEquals("$name[$j].enabled", ec.getBoolean("enabled"), dc.enabled)
                }
            }
        }
    }

    @Test fun controlRequestVectorsMatchContract() {
        val list = vectors.getJSONArray("control")
        assertTrue(list.length() >= 18)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val decoded = decodeCallControlRequest(vectorBytes(entry))
            val expect = entry.opt("expect")
            if (expect == "reject") {
                assertNull("control vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("control vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getString("requestId"), decoded.requestId)
                assertEquals(name, expected.getString("notificationId"), decoded.notificationId)
                assertEquals(name, expected.getString("controlId"), decoded.controlId)
                val expectedDesired = if (expected.isNull("desiredActive")) null else expected.getBoolean("desiredActive")
                assertEquals(name, expectedDesired, decoded.desiredActive)
            }
        }
    }

    @Test fun controlResultVectorsMatchContract() {
        val list = vectors.getJSONArray("controlResult")
        assertTrue(list.length() >= 18)
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val name = entry.getString("name")
            val decoded = decodeCallControlResult(vectorBytes(entry))
            val expect = entry.opt("expect")
            if (expect == "reject") {
                assertNull("controlResult vector [$name] should reject", decoded)
            } else {
                val expected = expect as JSONObject
                assertNotNull("controlResult vector [$name] should decode", decoded)
                decoded!!
                assertEquals(name, expected.getString("requestId"), decoded.requestId)
                assertEquals(name, expected.getString("notificationId"), decoded.notificationId)
                assertEquals(name, expected.getString("controlId"), decoded.controlId)
                assertEquals(name, expected.getString("status"), decoded.status.wire)
                val expectedReason = if (expected.isNull("reason")) null else expected.getString("reason")
                assertEquals(name, expectedReason, decoded.reason?.wire)
                val expectedActive = if (expected.isNull("active")) null else expected.getBoolean("active")
                assertEquals(name, expectedActive, decoded.active)
            }
        }
    }

    @Test fun roundTripEncodersProduceDecodableFrames() {
        val snapshot = CallControlsSnapshot(
            notificationId = "call-1",
            callType = CallControlCallType.ONGOING,
            controls = listOf(
                CallControlItem("audio:mute", CallControlRole.MUTE, "Mute", active = true, enabled = true),
                CallControlItem("audio:speaker", CallControlRole.SPEAKER, "Speaker", active = false, enabled = true),
                CallControlItem("notif:abcd1234", CallControlRole.HOLD, "Hold", active = null, enabled = true),
                CallControlItem("sys:hang_up", CallControlRole.HANG_UP, "Hang Up", active = null, enabled = true),
            ),
        )
        assertEquals(snapshot, decodeCallControlsSnapshot(snapshot.toJson().toString().toByteArray()))

        val req = CallControlRequest("4A8B2C1D-7E9F-4012-8345-6789ABCDEF01", "call-1", "audio:mute", desiredActive = true)
        val decodedReq = decodeCallControlRequest(req.toJson().toString().toByteArray())
        assertEquals(req.copy(requestId = req.requestId.lowercase()), decodedReq)

        val res = CallControlResult("4a8b2c1d-7e9f-4012-8345-6789abcdef01", "call-1", "audio:mute", CallControlStatus.DONE, active = true)
        assertEquals(res, decodeCallControlResult(res.toJson().toString().toByteArray()))
    }

    @Test fun ongoingCallControlsPlaceMuteSpeakerExtraHoldAndReserveHangUpLast() {
        val entries = buildCallControlEntries(
            callType = CallControlCallType.ONGOING,
            systemActions = listOf("hang_up" to "Hang Up"),
            extraNotificationActions = listOf(
                "tok-mute-dup" to "Mute",
                "tok-speaker-dup" to "Speakerphone",
                "tok-end-dup" to "End call",
                "tok-hold" to "Hold",
                "tok-bt" to "Bluetooth",
                "tok-rec" to "Record",
                "tok-add" to "Add call",
            ),
            audioMuted = true,
            speakerOn = false,
        )
        assertEquals(6, entries.size)
        assertEquals(
            listOf(
                AUDIO_MUTE_CONTROL_ID,
                notificationControlId("tok-speaker-dup"),
                notificationControlId("tok-hold"),
                notificationControlId("tok-bt"),
                notificationControlId("tok-rec"),
                SYSTEM_HANG_UP_CONTROL_ID,
            ),
            entries.map { it.controlId },
        )
        assertEquals(true, entries[0].active)
        assertEquals(CallControlRole.MUTE, entries[0].role)
        assertNull(entries[1].active)
        assertEquals("tok-speaker-dup", entries[1].actionToken)
        assertEquals(CallControlRole.SPEAKER, entries[1].role)
        assertEquals(CallControlRole.HOLD, entries[2].role)
        assertEquals(false, entries[2].active)
        assertEquals(CallControlRole.OTHER, entries[3].role)
        assertEquals(CallControlRole.HANG_UP, entries.last().role)
    }

    @Test fun incomingAndScreeningControlsExcludeAudioTogglesAndKeepExtraActions() {
        val incoming = buildCallControlEntries(
            callType = CallControlCallType.INCOMING,
            systemActions = listOf("decline" to "Decline", "answer" to "Answer"),
            extraNotificationActions = listOf("tok-ans-dup" to "Accept", "tok-msg" to "Message"),
            audioMuted = false,
            speakerOn = false,
        )
        assertEquals(listOf(SYSTEM_DECLINE_CONTROL_ID, SYSTEM_ANSWER_CONTROL_ID, notificationControlId("tok-msg")), incoming.map { it.controlId })
        assertEquals(listOf(CallControlRole.DECLINE, CallControlRole.ANSWER, CallControlRole.OTHER), incoming.map { it.role })

        val screening = buildCallControlEntries(
            callType = CallControlCallType.SCREENING,
            systemActions = listOf("hang_up" to "Hang Up", "answer" to "Answer"),
            extraNotificationActions = emptyList(),
            audioMuted = null,
            speakerOn = null,
        )
        assertEquals(listOf(SYSTEM_HANG_UP_CONTROL_ID, SYSTEM_ANSWER_CONTROL_ID), screening.map { it.controlId })
    }

    @Test fun roleClassificationAndTokenHelpersEnforceLimits() {
        assertEquals(CallControlRole.ANSWER to null, classifyExtraCallControlRole("Answer"))
        assertEquals(CallControlRole.ANSWER to null, classifyExtraCallControlRole("Accept"))
        assertEquals(CallControlRole.DECLINE to null, classifyExtraCallControlRole("Decline"))
        assertEquals(CallControlRole.DECLINE to null, classifyExtraCallControlRole("Reject"))
        assertEquals(CallControlRole.HANG_UP to null, classifyExtraCallControlRole("Hang Up"))
        assertEquals(CallControlRole.HANG_UP to null, classifyExtraCallControlRole("End call"))
        assertEquals(CallControlRole.HOLD to false, classifyExtraCallControlRole("Hold"))
        assertEquals(CallControlRole.HOLD to false, classifyExtraCallControlRole("Pause"))
        assertEquals(CallControlRole.HOLD to true, classifyExtraCallControlRole("Unhold"))
        assertEquals(CallControlRole.HOLD to true, classifyExtraCallControlRole("Resume call"))
        assertEquals(CallControlRole.OTHER to null, classifyExtraCallControlRole("Bluetooth"))

        val longSha = "a".repeat(64)
        val cid = notificationControlId(longSha)
        assertTrue(cid.length <= CallControlsLimits.CONTROL_ID_MAX)
        assertTrue(shouldRetainActionTokenAfterPerform(isCall = true, systemCallAction = null))
        assertFalse(shouldRetainActionTokenAfterPerform(isCall = true, systemCallAction = "END"))
        assertFalse(shouldRetainActionTokenAfterPerform(isCall = false, systemCallAction = null))
    }

    @Test fun voipAndFallbackCallsPreserveNotificationAnswerDeclineAndHangUpWhenSystemActionsAbsent() {
        val incomingVoip = buildCallControlEntries(
            callType = CallControlCallType.INCOMING,
            systemActions = emptyList(),
            extraNotificationActions = listOf(
                "tok-ans" to "Answer",
                "tok-dec" to "Decline",
                "tok-msg" to "Message",
            ),
            audioMuted = null,
            speakerOn = null,
        )
        assertEquals(
            listOf(notificationControlId("tok-ans"), notificationControlId("tok-dec"), notificationControlId("tok-msg")),
            incomingVoip.map { it.controlId },
        )
        assertEquals(
            listOf(CallControlRole.ANSWER, CallControlRole.DECLINE, CallControlRole.OTHER),
            incomingVoip.map { it.role },
        )

        val api26Incoming = buildCallControlEntries(
            callType = CallControlCallType.INCOMING,
            systemActions = listOf("answer" to "Answer"),
            extraNotificationActions = listOf(
                "tok-ans-dup" to "Answer",
                "tok-dec" to "Decline",
            ),
            audioMuted = null,
            speakerOn = null,
        )
        assertEquals(
            listOf(SYSTEM_ANSWER_CONTROL_ID, notificationControlId("tok-dec")),
            api26Incoming.map { it.controlId },
        )
        assertEquals(
            listOf(CallControlRole.ANSWER, CallControlRole.DECLINE),
            api26Incoming.map { it.role },
        )

        val ongoingVoip = buildCallControlEntries(
            callType = CallControlCallType.ONGOING,
            systemActions = emptyList(),
            extraNotificationActions = listOf(
                "tok-hang" to "Hang Up",
                "tok-end-dup" to "End call",
                "tok-mute" to "Mute",
                "tok-spk" to "Speaker",
                "tok-hold" to "Hold",
                "tok-bt" to "Bluetooth",
                "tok-kp" to "Keypad",
                "tok-add" to "Add call",
            ),
            audioMuted = false,
            speakerOn = true,
        )
        assertEquals(6, ongoingVoip.size)
        assertEquals(
            listOf(
                AUDIO_MUTE_CONTROL_ID,
                notificationControlId("tok-spk"),
                notificationControlId("tok-hold"),
                notificationControlId("tok-bt"),
                notificationControlId("tok-kp"),
                notificationControlId("tok-hang"),
            ),
            ongoingVoip.map { it.controlId },
        )
        assertEquals(CallControlRole.HANG_UP, ongoingVoip.last().role)
        assertEquals("Hang Up", ongoingVoip.last().title)
        assertEquals("tok-hang", ongoingVoip.last().actionToken)
    }

    @Test fun nativeKeypadAndExtraControlsAreKeptBeforeTheSystemKeypadFallback() {
        fun entries(actions: List<Pair<String, String>>) = buildCallControlEntries(
            callType = CallControlCallType.ONGOING,
            systemActions = listOf("hang_up" to "Hang up"),
            extraNotificationActions = actions,
            audioMuted = true,
            speakerOn = false,
            systemKeypadTitle = "Keypad on phone",
        )

        val withKeypad = entries(listOf("pad" to "Keypad", "add" to "Add call", "merge" to "Merge calls"))
        assertEquals(listOf("Mute", "Speaker", "Keypad", "Add call", "Merge calls", "Hang up"), withKeypad.map { it.title })
        assertEquals("pad", withKeypad.first { it.title == "Keypad" }.actionToken)
        val fallback = entries(listOf("hold" to "Hold"))
        assertEquals(SYSTEM_KEYPAD_CONTROL_ID, fallback[fallback.lastIndex - 1].controlId)
    }

    @Test fun callAudioOwnershipTracksManualOverridesAndRestoresOnlyOwnedAudio() = runTest {
        var now = 1_000L
        val platform = FakeCallAudioPlatform(muted = false, speaker = false)
        val audio = CallAudioController(platform, clock = { now })

        // Mac toggles mute & speaker on -> Continoid owns both.
        assertEquals(CallAudioController.SetOutcome(true, true), audio.setMute(true))
        assertEquals(CallAudioController.SetOutcome(true, true), audio.setSpeaker(true))
        assertTrue(audio.hasOwnedState())
        assertEquals(CallAudioController.State(muted = true, speakerOn = true), audio.currentState())

        // An accepted request is still pending until Android applies the route.
        val asyncPlatform = FakeCallAudioPlatform(muted = false, speaker = false, asyncSpeaker = true)
        val asyncAudio = CallAudioController(asyncPlatform, clock = { now })
        val requested = async { asyncAudio.setSpeaker(true) }
        delay(400)
        assertFalse(requested.isCompleted)
        assertFalse(asyncAudio.currentState().speakerOn)
        asyncPlatform.speaker = true
        assertEquals(CallAudioController.SetOutcome(true, true), requested.await())
        assertTrue(asyncAudio.hasOwnedState())

        // User manually turns speaker OFF locally on phone past echo window -> drops ownership!
        asyncPlatform.speaker = false
        now += 2_000L
        asyncAudio.onPlatformAudioChanged()
        assertEquals(CallAudioController.State(muted = false, speakerOn = false), asyncAudio.currentState())
        assertFalse(asyncAudio.hasOwnedState())

        // On main platform instance: call ends -> restoreOwned reverts Continoid-owned mute back to false,
        // leaves user's speaker choice alone.
        platform.speaker = true
        now += 2_000L
        audio.onPlatformAudioChanged()
        platform.speaker = false // user toggled speaker off manually
        audio.onPlatformAudioChanged()
        platform.speaker = true // pretend user switched speaker back on themselves later
        audio.restoreOwned()
        assertFalse(platform.muted)
        assertTrue(platform.speaker)
        assertFalse(audio.hasOwnedState())
    }

    @Test fun callAudioDoesNotClobberPreExistingMuteOrSpeaker() = runTest {
        val platform = FakeCallAudioPlatform(muted = true, speaker = true)
        val audio = CallAudioController(platform, clock = { 500L })

        // Request mute=true when user had already muted: no ownership taken.
        assertEquals(CallAudioController.SetOutcome(true, true), audio.setMute(true))
        assertFalse(audio.hasOwnedState())

        // Toggle speaker off from pre-existing speaker=true -> takes ownership (previous=true).
        assertEquals(CallAudioController.SetOutcome(true, false), audio.setSpeaker(false))
        assertTrue(audio.hasOwnedState())

        // Call ends -> speaker restored to pre-existing true, mute untouched true.
        audio.restoreOwned()
        assertTrue(platform.muted)
        assertTrue(platform.speaker)
    }

    @Test fun acceptedSpeakerRequestWithoutARouteChangeIsRefusedAndReleased() = runTest {
        val platform = FakeCallAudioPlatform(asyncSpeaker = true)
        val audio = CallAudioController(platform, clock = { 0L })
        assertEquals(CallAudioController.SetOutcome(false, false), audio.setSpeaker(true))
        assertEquals(1, platform.speakerRestores)
        assertFalse(audio.hasOwnedState())
        assertFalse(audio.currentState().speakerOn)
    }

    @Test fun speakerUsesConfirmedDialerRouteBeforeAudioManager() = runTest {
        val platform = FakeCallAudioPlatform(asyncSpeaker = true)
        val audio = CallAudioController(platform, clock = { 0L })
        assertEquals(CallAudioController.SetOutcome(true, true), audio.setSpeaker(null) { desired ->
            platform.speaker = desired
        })
        assertFalse(audio.hasOwnedState())
        assertEquals(CallAudioController.SetOutcome(true, false), audio.setSpeaker(null) { desired ->
            platform.speaker = desired
        })
        assertFalse(audio.hasOwnedState())
        assertEquals(0, platform.speakerRestores)
    }

    @Test fun speakerFallsBackToAudioManagerOnlyWhileCallIsAllowed() = runTest {
        val platform = FakeCallAudioPlatform()
        val audio = CallAudioController(platform, clock = { 0L })
        assertEquals(CallAudioController.SetOutcome(true, true), audio.setSpeaker(true) { })
        var allowed = true
        assertEquals(CallAudioController.SetOutcome(false, true), audio.setSpeaker(false, { allowed }) {
            allowed = false
        })
        assertTrue(platform.speaker)
    }

    private class FakeCallAudioPlatform(
        var muted: Boolean = false,
        var speaker: Boolean = false,
        var asyncSpeaker: Boolean = false,
    ) : CallAudioPlatform {
        var speakerRestores = 0
        override fun isMicrophoneMute(): Boolean = muted
        override fun setMicrophoneMute(muted: Boolean): Boolean {
            this.muted = muted
            return true
        }
        override fun isSpeakerOn(): Boolean = speaker
        override fun setSpeakerOn(on: Boolean): Boolean {
            if (!asyncSpeaker) this.speaker = on
            return true
        }
        override fun restoreSpeaker(previous: Boolean) {
            speakerRestores++
            speaker = previous
        }
        override fun releaseSpeakerOverride() {}
        override fun startObserving(onChanged: () -> Unit) {}
        override fun stopObserving() {}
    }
}
