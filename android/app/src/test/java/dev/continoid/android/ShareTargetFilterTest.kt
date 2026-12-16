package dev.continoid.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTargetFilterTest {
    private val id = "dev.continoid.android"

    @Test fun anotherAppsContentUriIsShareable() {
        assertTrue(isShareableStream("content", "com.android.providers.media.documents", id))
        assertTrue(isShareableStream("CONTENT", "media", id))
        assertTrue("a different app whose name only begins the same", isShareableStream("content", "dev.continoid.androidx.files", id))
    }

    @Test fun filePathsAndOtherSchemesAreDropped() {
        assertFalse(isShareableStream("file", null, id))
        assertFalse(isShareableStream("file", "", id))
        assertFalse(isShareableStream("http", "example.com", id))
        assertFalse(isShareableStream(null, null, id))
        assertFalse(isShareableStream("content", null, id))
    }

    @Test fun continoidsOwnProvidersAreDropped() {
        assertFalse(isShareableStream("content", "$id.fileprovider", id))
        assertFalse(isShareableStream("content", "$id.clipboard", id))
        assertFalse(isShareableStream("content", "DEV.CONTINOID.ANDROID.clipboard", id))
        assertFalse("a user-prefixed authority", isShareableStream("content", "0@$id.fileprovider", id))
        assertFalse(isShareableStream("content", id, id))
    }
}
