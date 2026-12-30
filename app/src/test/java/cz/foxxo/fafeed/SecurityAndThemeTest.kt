package cz.foxxo.fafeed

import cz.foxxo.fafeed.data.FaThumb
import cz.foxxo.fafeed.data.isFurAffinityHost
import cz.foxxo.fafeed.ui.theme.RatingAdult
import cz.foxxo.fafeed.ui.theme.RatingGeneral
import cz.foxxo.fafeed.ui.theme.RatingMature
import cz.foxxo.fafeed.ui.theme.ratingColor
import cz.foxxo.fafeed.ui.theme.ratingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAndThemeTest {

    @Test
    fun `isFurAffinityHost allows only furaffinity domain and subdomains`() {
        assertTrue(isFurAffinityHost("furaffinity.net"))
        assertTrue(isFurAffinityHost("www.furaffinity.net"))
        assertTrue(isFurAffinityHost("D.FURAFFINITY.NET"))
        assertFalse(isFurAffinityHost("evilfuraffinity.net"))
        assertFalse(isFurAffinityHost("furaffinity.net.evil.com"))
        assertFalse(isFurAffinityHost(""))
    }

    @Test
    fun `FaThumb detects recent upload placeholders within window`() {
        val nowMs = 1_800_000_000_000L
        val recentEpoch = (nowMs / 1000L) - 3600L // 1 hour ago
        val oldEpoch = (nowMs / 1000L) - 48L * 3600L // 48 hours ago

        assertTrue(FaThumb.mayBePlaceholder("https://t.furaffinity.net/123@600-$recentEpoch.jpg", nowMs))
        assertFalse(FaThumb.mayBePlaceholder("https://t.furaffinity.net/123@600-$oldEpoch.jpg", nowMs))
        assertFalse(FaThumb.mayBePlaceholder("https://t.furaffinity.net/123@600.jpg", nowMs))
    }

    @Test
    fun `FaThumb upgrades settled thumbnails to 600px but keeps fresh ones at 200px`() {
        val nowMs = 1_800_000_000_000L
        val recentEpoch = (nowMs / 1000L) - 3600L
        val oldEpoch = (nowMs / 1000L) - 48L * 3600L

        assertEquals(
            "https://t.furaffinity.net/123@600-$oldEpoch.jpg",
            FaThumb.highRes("https://t.furaffinity.net/123@200-$oldEpoch.jpg", nowMs),
        )
        assertEquals(
            "https://t.furaffinity.net/123@200-$recentEpoch.jpg",
            FaThumb.highRes("https://t.furaffinity.net/123@200-$recentEpoch.jpg", nowMs),
        )
        assertEquals(
            "https://a.furaffinity.net/avatar@200.gif",
            FaThumb.highRes("https://a.furaffinity.net/avatar@200.gif", nowMs),
        )
        assertEquals(
            "https://t.furaffinity.net/123@200.jpg",
            FaThumb.highRes("https://t.furaffinity.net/123@200.jpg", nowMs),
        )
    }

    @Test
    fun `rating color and label handle mixed case from detail pages`() {
        assertEquals(RatingAdult, ratingColor("Adult"))
        assertEquals("ADULT", ratingLabel("Adult"))
        assertEquals(RatingMature, ratingColor("MATURE"))
        assertEquals("MATURE", ratingLabel(" Mature "))
        assertEquals(RatingGeneral, ratingColor("General"))
        assertEquals("GENERAL", ratingLabel("General"))
    }
}
