package dev.continoid.android.codes

import java.io.File
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Code reader test's ground truth flow and report. Synthetic messages only. */
class CodeTestTest {
    private data class Sample(val id: String, val sender: String, val body: String, val codes: List<String>)

    private val samples = JSONObject(File(System.getProperty("continoid.repoRoot"), "protocol/test-vectors/otp-samples.json").readText())
        .getJSONArray("samples").let { list ->
            (0 until list.length()).map { index ->
                val item = list.getJSONObject(index)
                val codes = item.getJSONArray("code")
                Sample(item.getString("id"), item.getString("sender"), item.getString("body"), (0 until codes.length()).map(codes::getString))
            }
        }

    private val messages = samples.mapIndexed { index, sample ->
        TestMessage(index, sample.body, senderKind(sample.sender), scriptOf(sample.body))
    }

    private fun patternAnswers() = messages.associate { message ->
        val code = PatternBaseline.extract(message.body)?.let { CodeGuard.accept(it, message.body) ?: it }
        message.id to ExtractorAnswer(code, 1)
    }

    private fun truthLabels(run: CodeTestRun, ids: List<Int>): Map<Int, Label> = ids.associateWith { id ->
        samples[id].codes.firstOrNull()?.let { Label.Code(CodeGuard.accept(it, samples[id].body)!!) } ?: Label.NoCode
    }

    private val platform = PlatformFacts(36, CodeAccessStatus.NOT_LINKED, companionLinked = false, appOpAllowed = false, smsNotificationsSeen = 5, smsNotificationsHidden = 2)
    private val device = DeviceFacts("OnePlus", "CPH2449", "16", "0.6.0-rev.1-beta.12")

    @Test
    fun senderKindAndScript() {
        assertEquals(SenderKind.HEADER, senderKind("VM-HDFCBK"))
        assertEquals(SenderKind.HEADER, senderKind("GOOGLE"))
        assertEquals(SenderKind.NUMBER, senderKind("+91 98100 12345"))
        assertEquals(SenderKind.OTHER, senderKind(null))
        assertEquals(SenderKind.OTHER, senderKind("Mom & Dad"))
        assertEquals(Script.LATIN, scriptOf("OTP is 482913"))
        assertEquals(Script.DEVANAGARI, scriptOf("आपका कोड 482913 है"))
        assertEquals(Script.MIXED, scriptOf("आपका OTP 482913 है"))
        assertEquals(Script.OTHER, scriptOf("482913"))
    }

    @Test
    fun reviewQueueSamplesMessagesWithAndWithoutCodes() {
        val run = CodeTestRun(messages, mapOf(Extractor.PATTERN to patternAnswers()))
        val queue = run.reviewQueue(Random(7), auditPerSide = 3)
        assertEquals(6, queue.size)
        assertEquals(queue.size, queue.toSet().size)
        assertEquals(3, queue.count { run.agreedCode(it) != null })
        val otp03 = samples.indexOfFirst { it.id == "otp03" }
        assertEquals(listOf("XX3005"), run.candidates(otp03))
    }

    @Test
    fun reportCountsAgainstLabelsAndAgreements() {
        val run = CodeTestRun(messages, mapOf(Extractor.PATTERN to patternAnswers()))
        val queue = run.reviewQueue(Random(1), auditPerSide = messages.size)
        val report = CodeTestReport.build(run, truthLabels(run, queue), platform, device, 0)
        val pattern = report.scores.getValue(Extractor.PATTERN)

        // The research harness: the pattern got 24 of 30 codes, 5 wrong, 1 missed, 1 false alarm.
        assertEquals(24, pattern.codesRight)
        assertEquals(5, pattern.wrongCodes)
        assertEquals(1, pattern.misses)
        assertEquals(1, pattern.falseAlarms)
        assertEquals(11, pattern.correctNone)
        assertEquals(42, report.messagesRead)
        assertEquals(queue.size, report.reviewed)
        assertEquals(42 - queue.size, report.provisional)
        assertEquals(0, report.unknown)
    }

    @Test
    fun auditFindsSharedBlindSpots() {
        // The pattern misses the code in otp16.
        val otp16 = samples.indexOfFirst { it.id == "otp16" }
        val run = CodeTestRun(messages, mapOf(Extractor.PATTERN to patternAnswers()))
        assertTrue(run.agreed(otp16))
        val labels = mapOf(otp16 to Label.Code("381940"))
        val report = CodeTestReport.build(run, labels, platform, device, 0)
        assertEquals(1, report.auditNoneChecked)
        assertEquals(1, report.auditNoneWrong)
        assertEquals(1, report.scores.getValue(Extractor.PATTERN).misses)
    }

    @Test
    fun exportHoldsNoTextCodesOrSenders() {
        val run = CodeTestRun(messages, mapOf(Extractor.PATTERN to patternAnswers()))
        val queue = run.reviewQueue(Random(3))
        val json = CodeTestReport.build(run, truthLabels(run, queue), platform, device, 1_793_000_000_000).toJson().toString()
        for (sample in samples) {
            assertFalse(sample.id, json.contains(sample.sender))
            sample.codes.forEach { code -> assertFalse("${sample.id} $code", json.contains(code.filter { it.isLetterOrDigit() })) }
            // No 12-character run of any message survives.
            sample.body.windowed(12, 12).forEach { assertFalse(sample.id, json.contains(it)) }
        }
        listOf("HDFC", "SBI", "Paytm", "Amazon", "Google").forEach { assertFalse(it, json.contains(it, ignoreCase = true)) }
        val parsed = JSONObject(json)
        assertEquals(setOf("version", "createdAt", "device", "platform", "messages", "audit", "extractors"), parsed.keys().asSequence().toSet())
        assertEquals("not_linked", parsed.getJSONObject("platform").getString("codeAccess"))
        assertEquals(2, parsed.getJSONObject("platform").getInt("smsNotificationsHidden"))
        assertTrue(parsed.getJSONObject("extractors").getJSONObject("pattern").getJSONObject("byScript").has("latin"))
    }

    @Test
    fun percentileMatchesTheHarness() {
        assertEquals(0L, CodeTestReport.percentile(emptyList(), 0.5))
        assertEquals(3L, CodeTestReport.percentile(listOf(1L, 3L, 5L), 0.5))
        assertEquals(5L, CodeTestReport.percentile(listOf(1L, 3L, 5L), 0.95))
    }
}
