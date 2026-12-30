package cz.foxxo.fafeed.data

import java.io.IOException

data class FeedItem(
    val id: Long,
    val title: String,
    val author: String,
    val authorDisplay: String,
    val rating: String,
    val type: String,
    val thumbUrl: String,
    val width: Float,
    val height: Float,
) {
    val viewUrl: String get() = "${FaParser.BASE}/view/$id/"
    val authorUrl: String get() = "${FaParser.BASE}/user/$author/"
    val aspectRatio: Float
        get() = when {
            width > 0f && height > 0f -> (width / height).coerceIn(0.45f, 2.2f)
            else -> 1f
        }
    val isNsfw: Boolean get() = rating == "adult" || rating == "mature"
}

/**
 * Fur Affinity serves a "building thumbnail" placeholder from the *final* thumbnail URL
 * (`https://t.furaffinity.net/<id>@<size>-<uploadEpoch>.jpg`) until the thumbnail finishes
 * generating, and swaps it silently on the web. The URL never changes, so a plain image cache
 * would pin the placeholder forever. The `-<epoch>` token in the URL is the submission's upload
 * time in epoch seconds, which lets us recognise thumbnails that may still be placeholders and
 * load them fresh instead of caching them.
 */
object FaThumb {
    private val EPOCH_TOKEN = Regex("""-(\d{9,11})\.[A-Za-z0-9]+$""")
    private val SIZE_TOKEN = Regex("""@\d{3,4}(?=[-.])""")

    /** How long after upload a thumbnail can still be a "building" placeholder. */
    private const val PENDING_WINDOW_MS = 12L * 60 * 60 * 1000
    private const val HIGH_RES_SIZE = "@600"

    fun mayBePlaceholder(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val epoch = EPOCH_TOKEN.find(url)?.groupValues?.get(1)?.toLongOrNull() ?: return false
        val ageMs = nowMs - epoch * 1000
        return ageMs in 0..PENDING_WINDOW_MS
    }

    /**
     * FurAffinity's feed markup embeds 200px thumbnails, but the CDN can serve the same
     * image at 600px once generated. Fresh uploads keep the eager 200px variant until the
     * placeholder window passes, so we neither pin a "building thumbnail" nor stay blurry.
     */
    fun highRes(url: String, nowMs: Long = System.currentTimeMillis()): String {
        if (!url.startsWith("https://t.furaffinity.net/")) return url
        if (EPOCH_TOKEN.find(url) == null || mayBePlaceholder(url, nowMs)) return url
        return SIZE_TOKEN.replaceFirst(url, HIGH_RES_SIZE)
    }
}

data class WatchlistPage(val users: List<String>, val nextUrl: String?)

data class FeedPage(
    val items: List<FeedItem>,
    val nextUrl: String?,
    val loggedInUser: String?,
    val loginRequired: Boolean,
)

data class SubmissionDetail(
    val id: Long,
    val title: String,
    val author: String,
    val authorDisplay: String,
    val imageUrl: String,
    val dateEpoch: Long?,
    val description: String,
    val views: String,
    val favorites: String,
    val comments: String,
    val rating: String,
    val tags: List<String>,
    val downloadUrl: String?,
) {
    val viewUrl: String get() = "${FaParser.BASE}/view/$id/"
}

class FaAuthException(message: String = "FurAffinity session expired") : Exception(message)

/** FurAffinity sits behind a Cloudflare challenge and answered with the interstitial page. */
class FaBlockedException(message: String = "FurAffinity is behind a Cloudflare challenge") :
    IOException(message)
