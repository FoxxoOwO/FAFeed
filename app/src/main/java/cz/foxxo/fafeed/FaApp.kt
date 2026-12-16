package cz.foxxo.fafeed

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import cz.foxxo.fafeed.data.Accounts
import cz.foxxo.fafeed.data.FaClient
import cz.foxxo.fafeed.data.FaParser
import cz.foxxo.fafeed.data.Prefs
import cz.foxxo.fafeed.data.SecureStorage
import cz.foxxo.fafeed.data.isFurAffinityHost
import okhttp3.OkHttpClient
import okio.Path.Companion.toPath
import java.util.concurrent.TimeUnit

class FaApp : Application(), SingletonImageLoader.Factory {

    lateinit var secureStorage: SecureStorage
        private set

    lateinit var prefs: Prefs
        private set

    lateinit var accounts: Accounts
        private set

    lateinit var baseHttpClient: OkHttpClient
        private set

    lateinit var faClient: FaClient
        private set

    /** Disk cache for thumbnails / images, so scrolling back never re-downloads. */
    var imageDiskCache: DiskCache? = null
        private set

    override fun onCreate() {
        super.onCreate()
        secureStorage = SecureStorage(this)
        prefs = Prefs(this, secureStorage)
        accounts = Accounts(prefs, secureStorage)
        baseHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        faClient = FaClient(
            baseClient = baseHttpClient,
            userAgentProvider = { prefs.effectiveUserAgent },
            cookiesProvider = { prefs.cookies },
        )
        // One-time purge: older builds cached FA's "building thumbnail" placeholders under the
        // final thumbnail URL and kept serving them forever. Drop the whole image cache once so
        // stuck placeholders disappear; it re-warms quickly while browsing.
        if (!prefs.thumbCachePurged) {
            runCatching { cacheDir.resolve(DISK_CACHE_DIR).deleteRecursively() }
            prefs.thumbCachePurged = true
        }
        imageClient = baseHttpClient.newBuilder()
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val builder = req.newBuilder()
                    .header("User-Agent", prefs.effectiveUserAgent)
                if (isFurAffinityHost(req.url.host)) {
                    builder.header("Referer", FaParser.BASE + "/")
                    if (prefs.cookies.isNotBlank()) {
                        builder.header("Cookie", prefs.cookies)
                    } else {
                        builder.removeHeader("Cookie")
                    }
                } else {
                    builder.removeHeader("Cookie")
                    builder.removeHeader("Referer")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    private lateinit var imageClient: OkHttpClient

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val disk = DiskCache.Builder()
            .directory(context.cacheDir.resolve(DISK_CACHE_DIR).absolutePath.toPath())
            .maxSizeBytes(DISK_CACHE_MAX_BYTES)
            .build()
        imageDiskCache = disk

        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_PERCENT)
                    .build()
            }
            .diskCache(disk)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(220)
            .build()
    }

    companion object {
        /** Same directory Coil used implicitly before, so already cached thumbs stay valid. */
        const val DISK_CACHE_DIR = "coil3_disk_cache"
        const val DISK_CACHE_MAX_BYTES = 512L * 1024L * 1024L
        const val MEMORY_CACHE_PERCENT = 0.20
    }
}
