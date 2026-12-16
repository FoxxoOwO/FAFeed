package cz.foxxo.fafeed.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import cz.foxxo.fafeed.FaApp
import cz.foxxo.fafeed.R
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cz.foxxo.fafeed.data.FaAuthException
import cz.foxxo.fafeed.data.FaBlockedException
import cz.foxxo.fafeed.data.FaClient
import cz.foxxo.fafeed.data.Prefs
import cz.foxxo.fafeed.data.SubmissionDetail
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    id: Long,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit = {},
    onBlocked: () -> Unit = {},
    onSessionExpired: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as? FaApp
    val prefs = remember { app?.prefs ?: Prefs(context) }
    val client = remember { app?.faClient ?: FaClient(userAgentProvider = { prefs.effectiveUserAgent }) { prefs.cookies } }
    val resources = LocalResources.current

    var detail by remember(id) { mutableStateOf<SubmissionDetail?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var loading by remember(id) { mutableStateOf(true) }
    var reloadKey by remember(id) { mutableIntStateOf(0) }

    LaunchedEffect(id, reloadKey) {
        loading = true
        error = null
        try {
            detail = client.submission(id)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            when (t) {
                is FaAuthException -> {
                    error = resources.getString(R.string.session_expired)
                    onSessionExpired()
                }
                is FaBlockedException -> {
                    error = resources.getString(R.string.sync_blocked)
                    onBlocked()
                }
                else -> {
                    error = t.message ?: resources.getString(R.string.load_failed)
                }
            }
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = {
                    Text(
                        detail?.authorDisplay ?: stringResource(R.string.submission),
                        maxLines = 1,
                    )
                },
                actions = {
                    IconButton(onClick = { openInBrowser(context, "https://www.furaffinity.net/view/$id/") }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.open_on_fa_short))
                    }
                },
            )
        },
    ) { padding ->
        AnimatedContent(
            targetState = when {
                loading -> "loading"
                detail == null -> "error"
                else -> "content"
            },
            transitionSpec = {
                (slideInVertically(tween(260)) { it / 25 } + fadeIn(tween(220))) togetherWith
                    fadeOut(tween(140))
            },
            label = "detailState",
        ) { phase ->
            when (phase) {
                "loading" -> Box(
                    Modifier
                        .padding(padding)
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                "error" -> Box(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            error ?: stringResource(R.string.detail_error),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { reloadKey++ }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }

                else -> DetailContent(
                    detail = detail!!,
                    prefs = prefs,
                    client = client,
                    onOpenProfile = onOpenProfile,
                    modifier = Modifier.padding(padding),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    detail: SubmissionDetail,
    prefs: Prefs,
    client: FaClient,
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val scope = rememberCoroutineScope()
    var saving by remember(detail.id) { mutableStateOf(false) }
    var zoomOpen by remember(detail.id) { mutableStateOf(false) }
    val downloadTarget = detail.downloadUrl?.takeIf { it.isNotBlank() } ?: detail.imageUrl

    if (zoomOpen && detail.imageUrl.isNotBlank()) {
        ZoomableImageDialog(
            url = detail.imageUrl,
            contentDescription = detail.title,
            onDismiss = { zoomOpen = false },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        if (detail.imageUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { zoomOpen = true },
            ) {
                AsyncImage(
                    model = detail.imageUrl,
                    contentDescription = detail.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.ZoomIn,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.zoom_in),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                detail.title.ifBlank { stringResource(R.string.untitled) },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.clickable { onOpenProfile(detail.author) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = avatarUrl(detail.author),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        detail.authorDisplay,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    detail.dateEpoch?.let { epoch ->
                        Text(
                            formatDate(epoch, locale),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                RatingBadge(detail.rating)
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Stat(stringResource(R.string.views), detail.views)
                Stat(stringResource(R.string.favorites), detail.favorites)
                Stat(stringResource(R.string.comments), detail.comments)
            }

            Spacer(Modifier.height(18.dp))

            val downloadFailedMsg = stringResource(R.string.download_failed)
            val savingToDownloadsMsg = stringResource(R.string.downloading_to_downloads)
            val treeUri = prefs.downloadTreeUri

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (saving || downloadTarget.isBlank()) return@Button
                        saving = true
                        scope.launch {
                            val ok = saveImage(
                                context = context,
                                client = client,
                                url = downloadTarget,
                                cookies = prefs.cookies,
                                userAgent = prefs.effectiveUserAgent,
                                treeUri = treeUri,
                                fallbackName = "fa_${detail.id}.jpg",
                            )
                            saving = false
                            val message = when {
                                !ok -> downloadFailedMsg
                                treeUri.isBlank() -> savingToDownloadsMsg
                                else -> {
                                    val label = fileNameFor(downloadTarget, "fa_${detail.id}.jpg")
                                    resources.getString(R.string.saved_as, label)
                                }
                            }
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                    },
                    enabled = !saving && downloadTarget.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    if (saving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (saving) R.string.downloading else R.string.download))
                }
                OutlinedButton(
                    onClick = { openInBrowser(context, detail.viewUrl) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.open_on_fa_short))
                }
            }

            if (detail.description.isNotBlank()) {
                Spacer(Modifier.height(18.dp))
                SelectionContainer {
                    Text(
                        detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (detail.tags.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.tags.forEach { tag ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(tag, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(
            value.ifBlank { "–" },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatDate(epochSeconds: Long, locale: Locale): String =
    Instant.ofEpochSecond(epochSeconds)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))
