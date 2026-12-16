package cz.foxxo.fafeed.ui

import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.foxxo.fafeed.FaApp
import cz.foxxo.fafeed.data.AccountCredentials
import cz.foxxo.fafeed.data.Accounts
import cz.foxxo.fafeed.data.Backup
import cz.foxxo.fafeed.data.BackupData
import cz.foxxo.fafeed.data.Prefs
import cz.foxxo.fafeed.ui.theme.FaTheme
import kotlinx.coroutines.launch

private enum class Screen { LOGIN, FEED, DETAIL, PROFILE, CHALLENGE, ADD_ACCOUNT }

private data class UiRoute(
    val screen: Screen,
    val detailId: Long? = null,
    val profileUser: String? = null,
)

/** Scroll position to restore when the feed screen comes back from a detail/profile. */
data class FeedScroll(val index: Int = 0, val offset: Int = 0)

private val FeedScrollSaver = listSaver<FeedScroll?, Int>(
    save = { if (it == null) emptyList() else listOf(it.index, it.offset) },
    restore = { if (it.size == 2) FeedScroll(it[0], it[1]) else null },
)

@Composable
fun AppRoot(
    deepLink: String? = null,
    onDeepLinkHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as? FaApp
    val vm: FeedViewModel = viewModel()
    val updateVm: UpdateViewModel = viewModel()
    val prefs = remember { app?.prefs ?: Prefs(context) }
    val accounts = remember { app?.accounts ?: Accounts(context) }
    var accountList by remember { mutableStateOf(accounts.list()) }
    LaunchedEffect(Unit) {
        updateVm.autoCheckIfDue()
        accounts.ensureCurrent()
        accountList = accounts.list()
    }
    var loggedIn by remember { mutableStateOf(prefs.cookies.isNotBlank()) }
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var profileUser by rememberSaveable { mutableStateOf<String?>(null) }
    var addAccountOpen by remember { mutableStateOf(false) }
    var lang by remember { mutableStateOf(prefs.lang) }
    var theme by remember { mutableStateOf(prefs.theme) }
    var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
    // Kept here (not in FeedScreen) so the feed keeps its scroll position while a post is open.
    val feedListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    var feedScroll by rememberSaveable(stateSaver = FeedScrollSaver) { mutableStateOf(null) }
    // Kept here (not in ProfileScreen) so the artist gallery keeps its scroll position
    // while a post is open. Reset to top when a profile is opened fresh.
    val profileListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val scope = rememberCoroutineScope()

    fun openSubmission(id: Long) {
        feedScroll = FeedScroll(
            feedListState.firstVisibleItemIndex,
            feedListState.firstVisibleItemScrollOffset,
        )
        detailId = id
    }

    fun openProfile(user: String) {
        feedScroll = FeedScroll(
            feedListState.firstVisibleItemIndex,
            feedListState.firstVisibleItemScrollOffset,
        )
        scope.launch { profileListState.scrollToItem(0) }
        detailId = null
        profileUser = user
    }

    LaunchedEffect(deepLink) {
        val link = deepLink ?: return@LaunchedEffect
        when (val target = parseFaDeepLink(link)) {
            is FaDeepLink.Submission -> detailId = target.id
            is FaDeepLink.Profile -> {
                detailId = null
                profileUser = target.user
            }
            null -> Unit
        }
        onDeepLinkHandled()
    }

    fun switchAccount(user: String) {
        if (prefs.user.isNotBlank() && prefs.cookies.isNotBlank()) {
            val current = prefs.user
            accounts.save(AccountCredentials(current, prefs.cookies, prefs.userAgent))
            accounts.saveSnapshot(current, prefs.snapshot())
        }
        val target = accounts.get(user) ?: return
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        prefs.cookies = target.cookies
        prefs.user = target.user
        prefs.userAgent = target.userAgent
        accounts.active = target.user
        val snapshot = accounts.snapshot(user)
        if (snapshot != null) {
            prefs.restoreSnapshot(snapshot)
            vm.reloadFromStore()
            vm.start()
        } else {
            vm.clearAccountData()
            vm.onLoggedIn(target.cookies, target.user, target.userAgent)
        }
        vm.acknowledgeExpired()
        accountList = accounts.list()
        profileUser = null
        detailId = null
        feedScroll = null
        loggedIn = true
    }

    fun exportBackup(): String = Backup.serialize(
        BackupData(
            exportedAt = System.currentTimeMillis(),
            safeOnly = prefs.safeOnly,
            blurNsfw = prefs.blurNsfw,
            lang = prefs.lang,
            theme = prefs.theme,
            dynamicColor = prefs.dynamicColor,
            watchUsers = vm.followedUsers(),
            mutedUsers = prefs.mutedUsers,
            accountNames = accountList.map { it.user },
            downloadTreeUri = prefs.downloadTreeUri,
            downloadTreeName = prefs.downloadTreeName,
        ),
    )

    fun importBackup(json: String): Boolean {
        val data = Backup.parse(json) ?: return false
        vm.applyBackup(data)
        lang = prefs.lang
        theme = prefs.theme
        dynamicColor = prefs.dynamicColor
        return true
    }

    fun removeAccount(user: String) {
        val wasActive = accounts.active.equals(user, ignoreCase = true)
        accounts.remove(user)
        accountList = accounts.list()
        if (wasActive || accounts.active.isBlank()) {
            val next = accountList.firstOrNull()
            // Don't let switchAccount() save the removed account again.
            prefs.cookies = ""
            prefs.user = ""
            if (next != null) {
                switchAccount(next.user)
            } else {
                vm.logout()
                loggedIn = false
            }
        }
    }

    val route = when {
        !loggedIn || vm.sessionExpired -> UiRoute(Screen.LOGIN)
        addAccountOpen -> UiRoute(Screen.ADD_ACCOUNT)
        vm.blocked -> UiRoute(Screen.CHALLENGE)
        detailId != null -> UiRoute(Screen.DETAIL, detailId)
        profileUser != null -> UiRoute(Screen.PROFILE, profileUser = profileUser)
        else -> UiRoute(Screen.FEED)
    }

    FaTheme(theme = theme, dynamicColor = dynamicColor) {
    AppLocale(lang) {
    AnimatedContent(
        targetState = route,
        transitionSpec = {
            val forward = targetState.screen == Screen.DETAIL ||
                targetState.screen == Screen.PROFILE || targetState.screen == Screen.CHALLENGE ||
                targetState.screen == Screen.ADD_ACCOUNT
            val backward = initialState.screen == Screen.DETAIL ||
                initialState.screen == Screen.PROFILE || initialState.screen == Screen.CHALLENGE ||
                initialState.screen == Screen.ADD_ACCOUNT
            val openingPost = forward && !backward
            val closingPost = backward && !forward
            when {
                openingPost -> (slideInHorizontally(tween(260)) { it / 5 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(260)) { -it / 12 } + fadeOut(tween(160)))

                closingPost -> (slideInHorizontally(tween(260)) { -it / 12 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(260)) { it / 5 } + fadeOut(tween(160)))

                else -> fadeIn(tween(220)) togetherWith fadeOut(tween(160))
            }
        },
        label = "screen",
    ) { current ->
        when (current.screen) {
            Screen.LOGIN -> LoginScreen(
                onLoggedIn = { cookies, user, userAgent ->
                    accounts.save(AccountCredentials(user, cookies, userAgent))
                    accounts.active = user
                    accountList = accounts.list()
                    vm.acknowledgeExpired()
                    vm.onLoggedIn(cookies, user, userAgent)
                    profileUser = null
                    detailId = null
                    feedScroll = null
                    loggedIn = true
                },
            )

            Screen.DETAIL -> {
                BackHandler { detailId = null }
                DetailScreen(
                    id = current.detailId ?: 0L,
                    onBack = { detailId = null },
                    onOpenProfile = { user -> openProfile(user) },
                    onBlocked = { vm.markBlocked() },
                    onSessionExpired = { vm.markSessionExpired() },
                )
            }

            Screen.ADD_ACCOUNT -> LoginScreen(
                onLoggedIn = { cookies, user, userAgent ->
                    accounts.save(AccountCredentials(user, cookies, userAgent))
                    accountList = accounts.list()
                    addAccountOpen = false
                    switchAccount(user)
                },
                onCancel = { addAccountOpen = false },
            )

            Screen.CHALLENGE -> ChallengeScreen(
                onResolved = { cookies, agent -> vm.resolveChallenge(cookies, agent) },
                onCancel = { vm.acknowledgeBlocked() },
            )

            Screen.PROFILE -> {
                BackHandler { profileUser = null }
                ProfileScreen(
                    user = current.profileUser.orEmpty(),
                    listState = profileListState,
                    onBack = { profileUser = null },
                    onOpenSubmission = { detailId = it },
                    onBlocked = { vm.markBlocked() },
                    onSessionExpired = { vm.markSessionExpired() },
                )
            }

            Screen.FEED -> FeedScreen(
                vm = vm,
                updateVm = updateVm,
                listState = feedListState,
                lang = lang,
                onSetLang = { prefs.lang = it; lang = it },
                theme = theme,
                onSetTheme = { prefs.theme = it; theme = it },
                dynamicColor = dynamicColor,
                onSetDynamicColor = { prefs.dynamicColor = it; dynamicColor = it },
                accounts = accountList,
                activeAccount = accounts.active,
                onSwitchAccount = { switchAccount(it) },
                onRemoveAccount = { removeAccount(it) },
                onAddAccount = {
                    if (prefs.user.isNotBlank() && prefs.cookies.isNotBlank()) {
                        accounts.save(AccountCredentials(prefs.user, prefs.cookies, prefs.userAgent))
                        accounts.saveSnapshot(prefs.user, prefs.snapshot())
                        accountList = accounts.list()
                    }
                    runCatching {
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                    }
                    addAccountOpen = true
                },
                onExportBackup = ::exportBackup,
                onImportBackup = ::importBackup,
                onOpenSubmission = { openSubmission(it) },
                onOpenProfile = { openProfile(it) },
                scrollRestore = feedScroll,
                onScrollRestored = { feedScroll = null },
                onLogout = {
                    if (prefs.user.isNotBlank() && prefs.cookies.isNotBlank()) {
                        accounts.save(AccountCredentials(prefs.user, prefs.cookies, prefs.userAgent))
                        accounts.saveSnapshot(prefs.user, prefs.snapshot())
                        accountList = accounts.list()
                    }
                    accounts.active = ""
                    runCatching {
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                    }
                    vm.logout()
                    vm.acknowledgeExpired()
                    profileUser = null
                    detailId = null
                    feedScroll = null
                    loggedIn = false
                },
            )
        }
    }
    UpdateDialog(vm = updateVm)
    }
    }
}
