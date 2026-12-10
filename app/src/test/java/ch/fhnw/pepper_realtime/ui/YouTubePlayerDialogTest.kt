package ch.fhnw.pepper_realtime.ui

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

class YouTubePlayerDialogTest {
    @Test
    fun `repeated close notifies listener only once`() {
        val listener = mock<YouTubePlayerDialog.PlayerEventListener>()
        val player = YouTubePlayerDialog(mock<Context>(), listener)
        player.closePlayer()
        player.closePlayer()
        verify(listener, times(1)).onPlayerClosed()
    }

    @Test
    fun `validates youtube video ids strictly`() {
        assertTrue(YouTubePlayerDialog.isValidVideoId("dQw4w9WgXcQ"))
        assertTrue(YouTubePlayerDialog.isValidVideoId("abc_DEF-123"))
        assertFalse(YouTubePlayerDialog.isValidVideoId(""))
        assertFalse(YouTubePlayerDialog.isValidVideoId("bad\"id<script>"))
        assertFalse(YouTubePlayerDialog.isValidVideoId("https://youtube.com/watch?v=123"))
    }

    @Test
    fun `direct embed url and headers configure unmuted autoplay with valid https referer`() {
        val url = YouTubePlayerDialog.buildEmbedUrl("dQw4w9WgXcQ")
        assertTrue(url.startsWith("https://www.youtube.com/embed/dQw4w9WgXcQ?"))
        assertTrue(url.contains("autoplay=1"))
        assertTrue(url.contains("mute=0"))
        assertTrue(url.contains("playsinline=1"))

        val headers = YouTubePlayerDialog.buildEmbedHeaders()
        assertEquals("https://pepper-realtime.fhnw.ch/", headers["Referer"])

        assertTrue(YouTubePlayerDialog.EMBED_AUTO_UNMUTE_JS.contains("v.muted = false"))
        assertTrue(YouTubePlayerDialog.EMBED_AUTO_UNMUTE_JS.contains("onEmbedError"))
    }

    @Test
    fun `webview allowlist permits player origin and youtube hosts only`() {
        assertTrue(YouTubePlayerDialog.shouldAllowUrlInWebView(YouTubePlayerDialog.PLAYER_ORIGIN))
        assertTrue(YouTubePlayerDialog.shouldAllowUrlInWebView("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertTrue(YouTubePlayerDialog.shouldAllowUrlInWebView("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(YouTubePlayerDialog.shouldAllowUrlInWebView("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertFalse(YouTubePlayerDialog.shouldAllowUrlInWebView("https://example.com/phishing"))
    }
}
