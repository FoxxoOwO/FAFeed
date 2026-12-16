package cz.foxxo.fafeed.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.foxxo.fafeed.FaApp
import cz.foxxo.fafeed.R
import cz.foxxo.fafeed.data.FaAuthException
import cz.foxxo.fafeed.data.FaBlockedException
import cz.foxxo.fafeed.data.FaClient
import cz.foxxo.fafeed.data.FaParser
import cz.foxxo.fafeed.data.FeedItem
import cz.foxxo.fafeed.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class ProfileState(
    val items: List<FeedItem> = emptyList(),
    val nextUrl: String? = null,
    val loading: Boolean = true,
    val moreLoading: Boolean = false,
    val errorRes: Int? = null,
    val errorMessage: String? = null,
    val authExpired: Boolean = false,
    val blocked: Boolean = false,
    val loadedUser: String = "",
)

/** Full gallery of one watched account, loaded page by page. */
class ProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val faApp = app as? FaApp
    private val prefs = faApp?.prefs ?: Prefs(app)
    private val client = faApp?.faClient ?: FaClient(userAgentProvider = { prefs.effectiveUserAgent }) { prefs.cookies }

    var state by mutableStateOf(ProfileState())
        private set

    fun load(user: String) {
        if (user.isBlank() || (state.loadedUser == user && state.errorRes == null && state.errorMessage == null)) return
        state = ProfileState(loadedUser = user)
        viewModelScope.launch {
            val page = runCatching { client.feed(galleryUrl(user)) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    fail(it)
                    return@launch
                }
            if (page.loginRequired) {
                fail(FaAuthException())
                return@launch
            }
            state = ProfileState(
                items = page.items.distinctBy { it.id },
                nextUrl = page.nextUrl,
                loading = false,
                loadedUser = user,
            )
        }
    }

    fun loadMore() {
        val url = state.nextUrl
        if (url.isNullOrBlank() || state.moreLoading || state.errorRes != null || state.errorMessage != null) return
        state = state.copy(moreLoading = true)
        viewModelScope.launch {
            val page = runCatching { client.feed(url) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    fail(it)
                    return@launch
                }
            if (page.loginRequired) {
                fail(FaAuthException())
                return@launch
            }
            state = state.copy(
                items = (state.items + page.items).distinctBy { it.id },
                nextUrl = page.nextUrl,
                moreLoading = false,
            )
        }
    }

    fun retry() {
        val user = state.loadedUser
        state = ProfileState()
        load(user)
    }

    fun retryLoadMore() {
        state = state.copy(errorRes = null, errorMessage = null, authExpired = false, blocked = false)
        loadMore()
    }

    private fun fail(error: Throwable) {
        state = state.copy(
            loading = false,
            moreLoading = false,
            authExpired = error is FaAuthException,
            blocked = error is FaBlockedException,
            errorRes = when (error) {
                is FaAuthException -> R.string.session_expired
                is FaBlockedException -> R.string.sync_blocked
                else -> if (error.message.isNullOrBlank()) R.string.load_failed else null
            },
            errorMessage = if (error is FaAuthException || error is FaBlockedException) null else error.message,
        )
    }

    companion object {
        fun galleryUrl(user: String): String = "${FaParser.BASE}/gallery/$user/"
    }
}
