package cz.foxxo.fafeed.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import cz.foxxo.fafeed.data.FA_USER_AGENT
import cz.foxxo.fafeed.data.FaClient
import cz.foxxo.fafeed.data.FaParser
import cz.foxxo.fafeed.data.isFurAffinityHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun openInBrowser(context: Context, url: String) {
    val uri = runCatching { url.toUri() }.getOrNull() ?: return
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return

    val probeIntent = Intent(Intent.ACTION_VIEW, "https://example.com".toUri())
    val pm = context.packageManager
    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(probeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }
    val externalBrowser = resolved
        .mapNotNull { it.activityInfo?.packageName }
        .firstOrNull { it != context.packageName }

    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (externalBrowser != null) setPackage(externalBrowser)
        }
        context.startActivity(intent)
    }
}

fun avatarUrl(author: String): String = "https://a.furaffinity.net/$author.gif"

fun fileNameFor(url: String, fallback: String): String =
    url.substringAfterLast('/').substringBefore('?').ifBlank { fallback }

/**
 * Saves an image either into the folder picked by the user (SAF tree) or, when none is set,
 * through DownloadManager into Downloads/FAFeed.
 *
 * @return true when the file was written or the system download was enqueued.
 */
suspend fun saveImage(
    context: Context,
    client: FaClient,
    url: String,
    cookies: String,
    userAgent: String,
    treeUri: String,
    fallbackName: String,
): Boolean {
    if (url.isBlank()) return false
    val fileName = fileNameFor(url, fallbackName)

    if (treeUri.isBlank()) {
        val uri = runCatching { url.toUri() }.getOrNull() ?: return false
        val request = DownloadManager.Request(uri)
            .setTitle(fileName)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "FAFeed/$fileName")
            .addRequestHeader("User-Agent", userAgent.ifBlank { FA_USER_AGENT })
        if (isFurAffinityHost(uri.host.orEmpty())) {
            request.addRequestHeader("Referer", FaParser.BASE + "/")
            if (cookies.isNotBlank()) request.addRequestHeader("Cookie", cookies)
        }
        return runCatching {
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            true
        }.getOrDefault(false)
    }

    return withContext(Dispatchers.IO) {
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, treeUri.toUri())
                ?: return@runCatching false
            val baseName = fileName.substringBeforeLast('.', fileName)
            val mime = when (fileName.substringAfterLast('.', "").lowercase()) {
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            tree.findFile(fileName)?.delete()
            val file = tree.createFile(mime, baseName) ?: return@runCatching false
            var ok = false
            try {
                context.contentResolver.openOutputStream(file.uri)?.use { out ->
                    client.downloadTo(url, out)
                    ok = true
                }
            } finally {
                if (!ok) runCatching { file.delete() }
            }
            ok
        }.getOrDefault(false)
    }
}
