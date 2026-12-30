package cz.foxxo.fafeed.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.foxxo.fafeed.FaApp
import cz.foxxo.fafeed.R
import cz.foxxo.fafeed.data.BackupData
import cz.foxxo.fafeed.data.FaAuthException
import cz.foxxo.fafeed.data.FaBlockedException
import cz.foxxo.fafeed.data.FaClient
import cz.foxxo.fafeed.data.FeedItem
import cz.foxxo.fafeed.data.FeedMerge
import cz.foxxo.fafeed.data.FeedRepository
import cz.foxxo.fafeed.data.FeedStore
import cz.foxxo.fafeed.data.Prefs
import cz.foxxo.fafeed.data.SyncMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Accepts "@Name", "name/" or a profile URL ending and stores a canonical lowercase name. */
fun normalizeUser(raw: String): String = raw.trim()
    .removePrefix("@")
    .substringBefore('/')
    .trim()
    .lowercase()
    .filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }

data class FeedState(
    val items: List<FeedItem> = emptyList(),
    val visibleCount: Int = 30,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    val errorRes: Int? = null,
    val errorArg: String? = null,
    val user: String = "",
    val safeOnly: Boolean = false,
    val blurNsfw: Boolean = true,
    val followedCount: Int = 0,
    val lastSyncAt: Long = 0L,
    val addedLastSync: Int = 0,
    /** Local search over the posts already loaded from the feed. */
    val query: String = "",
    /** Empty means all ratings, otherwise one of "general", "mature", "adult". */
    val rating: String = "",
    /** Lowercased usernames hidden from the feed. */
    val mutedUsers: Set<String> = emptySet(),
    /** Ids of posts added since the last time the user marked the feed as read. */
    val newIds: Set<Long> = emptySet(),
) {
    private val shown: List<FeedItem> by lazy(LazyThreadSafetyMode.NONE) {
        items.filter { item ->
            val matchesSafe = !safeOnly || !item.isNsfw
            val matchesMute = mutedUsers.none { it.equals(item.author, ignoreCase = true) }
            val matchesRating = rating.isBlank() || item.rating.equals(rating, ignoreCase = true)
            val matchesQuery = query.isBlank() ||
                item.title.contains(query, ignoreCase = true) ||
                item.author.contains(query, ignoreCase = true) ||
                item.authorDisplay.contains(query, ignoreCase = true)
            matchesSafe && matchesMute && matchesRating && matchesQuery
        }
    }

    val visibleItems: List<FeedItem> get() = shown.take(visibleCount)
    val hasMore: Boolean get() = shown.size > visibleItems.size
    val totalShown: Int get() = shown.size
}

class FeedViewModel(app: Application) : AndroidViewModel(app) {

    private val faApp = app as? FaApp
    private val prefs = faApp?.prefs ?: Prefs(app)
    private val store = FeedStore(prefs)
    private val client = faApp?.faClient ?: FaClient(userAgentProvider = { prefs.effectiveUserAgent }) { prefs.cookies }
    private val repository = FeedRepository(client, store) { prefs.user }
    private var unreadBaseline = prefs.unreadBaselineId
    private var readIds = prefs.readIds.filter { it > unreadBaseline }.toSet()

    var state by mutableStateOf(
        FeedState(
            items = store.loadItems(),
            user = prefs.user,
            safeOnly = prefs.safeOnly,
            blurNsfw = prefs.blurNsfw,
            followedCount = store.loadUsers().size,
            lastSyncAt = store.lastSyncAt,
            mutedUsers = prefs.mutedUsers,
        )
    )
        private set

    init {
        // First run (or first run after sign-out): don't mark the whole cached feed as new.
        if (unreadBaseline == 0L && state.items.isNotEmpty()) {
            unreadBaseline = FeedMerge.newestId(state.items)
            prefs.unreadBaselineId = unreadBaseline
        }
        readIds = readIds.filter { it > unreadBaseline }.toSet()
    }

    /** Set when FA answers with the login wall – the UI shows the login screen again. */
    var sessionExpired by mutableStateOf(false)
        private set

    /** Set when Cloudflare blocks the request; the UI offers a WebView to finish the check. */
    var blocked by mutableStateOf(false)
        private set

    private var started = false
    private var syncing = false
    private var syncJob: Job? = null

    fun start() {
        if (started) return
        started = true
        val stale = System.currentTimeMillis() - store.lastSyncAt > SYNC_TTL_MS
        when {
            state.items.isEmpty() -> refresh(full = true)
            stale -> refresh(full = false)
        }
    }

    fun refresh(full: Boolean = false) {
        if (syncing) return
        syncing = true
        val firstRun = state.items.isEmpty()
        state = state.copy(
            loading = firstRun,
            refreshing = !firstRun,
            errorRes = null,
            errorArg = null,
            progressDone = 0,
            progressTotal = 0,
        )
        val launched = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val thisJob = coroutineContext[Job]
            try {
                val result = repository.sync(
                    mode = if (full || firstRun) SyncMode.FULL else SyncMode.QUICK,
                    onProgress = { done, total ->
                        if (total > 0) {
                            viewModelScope.launch {
                                if (syncJob === thisJob && (state.loading || state.refreshing)) {
                                    state = state.copy(progressDone = done, progressTotal = total)
                                }
                            }
                        }
                    },
                    onItems = { items ->
                        viewModelScope.launch {
                            if (syncJob === thisJob && (state.loading || state.refreshing)) {
                                val baseline = unreadBaseline
                                state = state.copy(
                                    items = items,
                                    newIds = if (baseline == 0L) {
                                        state.newIds
                                    } else {
                                        items.filter { it.id > baseline && it.id !in readIds }
                                            .map { it.id }
                                            .toSet()
                                    },
                                )
                            }
                        }
                    },
                )
                val loaded = store.loadItems()
                if (unreadBaseline == 0L) {
                    unreadBaseline = FeedMerge.newestId(loaded)
                    prefs.unreadBaselineId = unreadBaseline
                }
                readIds = readIds.filter { it > unreadBaseline }.toSet()
                state = state.copy(
                    items = loaded,
                    newIds = loaded.filter { it.id > unreadBaseline && it.id !in readIds }.map { it.id }.toSet(),
                    loading = false,
                    refreshing = false,
                    errorRes = null,
                    errorArg = null,
                    followedCount = result.totalUsers,
                    lastSyncAt = store.lastSyncAt,
                    addedLastSync = result.added,
                    progressDone = result.scannedUsers,
                    progressTotal = result.totalUsers,
                )
            } catch (_: CancellationException) {
                // Account switch or logout cancelled this sync; avoid overwriting new state.
            } catch (t: Throwable) {
                if (t is FaAuthException) sessionExpired = true
                if (t is FaBlockedException) blocked = true
                val (res, arg) = errorInfo(t)
                state = state.copy(
                    loading = false,
                    refreshing = false,
                    errorRes = res,
                    errorArg = arg,
                )
            } finally {
                if (syncJob === thisJob) {
                    syncing = false
                    syncJob = null
                }
            }
        }
        syncJob = launched
        launched.start()
    }

    fun syncAll() = refresh(full = true)

    fun followedUsers(): List<String> = store.loadUsers()

    fun clearAccountData() {
        syncJob?.cancel()
        syncJob = null
        syncing = false
        prefs.cachedFeed = ""
        prefs.watchUsers = ""
        prefs.scanState = ""
        prefs.scanIndex = 0
        prefs.lastSyncAt = 0L
        prefs.usersFetchedAt = 0L
        prefs.unreadBaselineId = 0L
        prefs.readIds = emptySet()
    }

    /** Reloads a different account's snapshot without losing the stored feed. */
    fun reloadFromStore() {
        syncJob?.cancel()
        syncJob = null
        syncing = false
        unreadBaseline = prefs.unreadBaselineId
        readIds = prefs.readIds.filter { it > unreadBaseline }.toSet()
        val items = store.loadItems()
        if (unreadBaseline == 0L && items.isNotEmpty()) {
            unreadBaseline = FeedMerge.newestId(items)
            prefs.unreadBaselineId = unreadBaseline
        }
        state = FeedState(
            items = items,
            user = prefs.user,
            safeOnly = prefs.safeOnly,
            blurNsfw = prefs.blurNsfw,
            followedCount = store.loadUsers().size,
            lastSyncAt = store.lastSyncAt,
            mutedUsers = prefs.mutedUsers,
            newIds = items.filter { it.id > unreadBaseline && it.id !in readIds }.map { it.id }.toSet(),
        )
        started = false
    }

    /** Restores preferences and the watchlist from a backup; sessions are not restored. */
    fun applyBackup(data: BackupData) {
        prefs.safeOnly = data.safeOnly
        prefs.blurNsfw = data.blurNsfw
        prefs.lang = data.lang
        prefs.theme = data.theme
        prefs.dynamicColor = data.dynamicColor
        prefs.mutedUsers = data.mutedUsers
        val hasTreePermission = data.downloadTreeUri.isNotBlank() &&
            getApplication<Application>().contentResolver.persistedUriPermissions.any {
                it.uri.toString() == data.downloadTreeUri && it.isWritePermission
            }
        if (hasTreePermission) {
            prefs.downloadTreeUri = data.downloadTreeUri
            prefs.downloadTreeName = data.downloadTreeName
        } else {
            prefs.downloadTreeUri = ""
            prefs.downloadTreeName = ""
        }
        store.saveUsers(data.watchUsers)
        state = state.copy(
            safeOnly = data.safeOnly,
            blurNsfw = data.blurNsfw,
            mutedUsers = prefs.mutedUsers,
            followedCount = data.watchUsers.size,
            newIds = emptySet(),
            query = "",
            rating = "",
        )
    }

    fun loadMore() {
        state = state.copy(visibleCount = state.visibleCount + PAGE_SIZE)
    }

    /** Called when the user opens one post: only that post stops being "new". */
    fun markRead(id: Long) {
        if (id !in state.newIds) return
        readIds = readIds + id
        prefs.readIds = readIds
        state = state.copy(newIds = state.newIds - id)
    }

    /** Called when the user taps the "new posts" indicator in the top bar. */
    fun markAllSeen() {
        unreadBaseline = FeedMerge.newestId(state.items)
        prefs.unreadBaselineId = unreadBaseline
        readIds = emptySet()
        prefs.readIds = readIds
        state = state.copy(newIds = emptySet())
    }

    fun setSafeOnly(value: Boolean) {
        prefs.safeOnly = value
        state = state.copy(safeOnly = value)
    }

    fun setBlurNsfw(value: Boolean) {
        prefs.blurNsfw = value
        state = state.copy(blurNsfw = value)
    }

    fun setQuery(value: String) {
        state = state.copy(query = value)
    }

    /** Passing the already selected rating clears the filter. */
    fun setRating(value: String) {
        state = state.copy(rating = if (state.rating.equals(value, ignoreCase = true)) "" else value)
    }

    fun muteUser(user: String) {
        val name = normalizeUser(user)
        if (name.isBlank()) return
        prefs.mutedUsers = prefs.mutedUsers + name
        state = state.copy(mutedUsers = prefs.mutedUsers)
    }

    fun unmuteUser(user: String) {
        prefs.mutedUsers = prefs.mutedUsers - user.lowercase()
        state = state.copy(mutedUsers = prefs.mutedUsers)
    }

    fun logout() {
        syncJob?.cancel()
        syncJob = null
        syncing = false
        prefs.clearSession()
        unreadBaseline = 0L
        readIds = emptySet()
        state = FeedState(mutedUsers = prefs.mutedUsers)
        started = false
        sessionExpired = true
        blocked = false
    }

    fun markSessionExpired() {
        sessionExpired = true
    }

    fun markBlocked() {
        blocked = true
    }

    fun acknowledgeExpired() {
        sessionExpired = false
    }

    fun acknowledgeBlocked() {
        blocked = false
    }

    /** Resumes sync with cookies/UA obtained after the user solved the WebView challenge. */
    fun resolveChallenge(cookies: String, userAgent: String) {
        if (cookies.isBlank()) return
        prefs.cookies = cookies
        if (userAgent.isNotBlank()) prefs.userAgent = userAgent
        blocked = false
        refresh(full = false)
    }

    fun onLoggedIn(cookies: String, user: String, userAgent: String) {
        syncJob?.cancel()
        syncJob = null
        syncing = false
        prefs.cookies = cookies
        prefs.user = user
        if (userAgent.isNotBlank()) prefs.userAgent = userAgent
        sessionExpired = false
        blocked = false
        unreadBaseline = prefs.unreadBaselineId
        readIds = prefs.readIds.filter { it > unreadBaseline }.toSet()
        state = FeedState(
            user = user,
            safeOnly = prefs.safeOnly,
            blurNsfw = prefs.blurNsfw,
            mutedUsers = prefs.mutedUsers,
        )
        started = false
        start()
    }

    private fun errorInfo(t: Throwable): Pair<Int, String?> = when (t) {
        is FaAuthException -> R.string.session_expired to null
        is FaBlockedException -> R.string.sync_blocked to null
        else -> R.string.sync_failed to (t.message ?: t::class.simpleName ?: "")
    }

    companion object {
        const val PAGE_SIZE = 30
        const val SYNC_TTL_MS = 10 * 60 * 1000L
    }
}