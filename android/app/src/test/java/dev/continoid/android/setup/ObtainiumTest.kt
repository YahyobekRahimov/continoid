package dev.continoid.android.setup

import dev.continoid.android.UpdateChannel
import java.net.URLDecoder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Android builder must produce exactly the links scripts/continoid/obtainium.py writes into the README
 * and the website. The expected strings are that script's output (python3 obtainium.py links --deep).
 */
class ObtainiumTest {
    private val prefix = "obtainium://app/%7B%22id%22%3A%22com.continoid.app%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fcontinoid%2Fcontinoid%22%2C%22author%22%3A%22Continoid%22%2C%22name%22%3A%22Continoid%22%2C%22additionalSettings%22%3A%22"

    @Test
    fun linksMatchTheReleaseScript() {
        assertEquals(prefix + "%7B%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D", Obtainium.link(UpdateChannel.STABLE))
        assertEquals(
            prefix + "%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B(-rev%5B.%5D%5B0-9%5D%2B)%3F(-beta%5B.%5D%5B0-9%5D%2B)%3F%24%5C%22%7D%22%7D",
            Obtainium.link(UpdateChannel.BETA),
        )
        assertEquals(
            prefix + "%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B%5B.%5D%5B0-9%5D%2B(-rev%5B.%5D%5B0-9%5D%2B)%3F(-(beta%7Cnightly)%5B.%5D%5B0-9%5D%2B)%3F%24%5C%22%7D%22%7D",
            Obtainium.link(UpdateChannel.NIGHTLY),
        )
    }

    @Test
    fun webLinkMatchesTheReleaseScript() {
        assertEquals(
            "https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522com.continoid.app%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Fcontinoid%252Fcontinoid%2522%252C%2522author%2522%253A%2522Continoid%2522%252C%2522name%2522%253A%2522Continoid%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522includePrereleases%255C%2522%253Atrue%252C%255C%2522filterReleaseTitlesByRegEx%255C%2522%253A%255C%2522%255B0-9%255D%252B%255B.%255D%255B0-9%255D%252B%255B.%255D%255B0-9%255D%252B%28-rev%255B.%255D%255B0-9%255D%252B%29%253F%28-beta%255B.%255D%255B0-9%255D%252B%29%253F%2524%255C%2522%257D%2522%257D",
            Obtainium.webLink(UpdateChannel.BETA),
        )
    }

    @Test
    fun linkDecodesToTheAppJson() {
        UpdateChannel.entries.forEach { channel ->
            val json = JSONObject(URLDecoder.decode(Obtainium.link(channel).removePrefix("obtainium://app/"), "UTF-8"))
            assertEquals("com.continoid.app", json.getString("id"))
            assertEquals("https://github.com/continoid/continoid", json.getString("url"))
            assertEquals("Continoid", json.getString("author"))
            assertEquals("Continoid", json.getString("name"))
            val settings = JSONObject(json.getString("additionalSettings"))
            assertEquals(channel != UpdateChannel.STABLE, settings.getBoolean("includePrereleases"))
            assertEquals(channel != UpdateChannel.STABLE, settings.has("filterReleaseTitlesByRegEx"))
        }
        assertFalse(Obtainium.link(UpdateChannel.BETA).contains('+'))
        assertTrue(Obtainium.link(UpdateChannel.BETA).matches(Regex("""^obtainium://app/[A-Za-z0-9\-_.!~*'()%]+$""")))
    }

    @Test
    fun filtersMatchEachChannelsReleaseTitles() {
        val titles = mapOf(
            "stable" to "Continoid 1.0.0",
            "beta" to "Continoid 1.0.0-beta.2",
            "nightly" to "Continoid 1.0.0-nightly.20261116",
            "stable-0.x" to "Continoid 0.6.0-rev.1",
            "beta-0.x" to "Continoid 0.11.0-rev.1-beta.3",
            "nightly-0.x" to "Continoid 0.10.0-rev.1-nightly.20261108",
            "models" to "Continoid code model (on-device)",
            "channels" to "Update channels",
            "cli" to "continoid 0.3.0 (agent command)",
        )
        fun matching(filter: String) = titles.filterValues { Regex(filter).containsMatchIn(it) }.keys
        assertEquals(setOf("stable", "beta", "stable-0.x", "beta-0.x"), matching(Obtainium.BETA_FILTER))
        assertEquals(setOf("stable", "beta", "nightly", "stable-0.x", "beta-0.x", "nightly-0.x"), matching(Obtainium.NIGHTLY_FILTER))
    }
}
