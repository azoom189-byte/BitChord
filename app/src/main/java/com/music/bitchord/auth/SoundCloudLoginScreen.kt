package com.music.bitchord.auth

import android.annotation.SuppressLint
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.music.bitchord.data.web.QuietWebChromeClient

private const val SOUNDCLOUD_LOGIN_URL = "https://soundcloud.com/signin"

private val SOUNDCLOUD_COOKIE_URLS = listOf(
    "https://soundcloud.com",
    "https://m.soundcloud.com",
    "https://secure.soundcloud.com",
    "https://api-v2.soundcloud.com",
)

private val SOUNDCLOUD_LOGIN_HOSTS = listOf(
    "soundcloud.com",
    "sndcdn.com",
    "google.com",
    "gstatic.com",
    "googleusercontent.com",
    "facebook.com",
    "apple.com",
)

private fun isSoundCloudLoginHost(uri: Uri?): Boolean {
    if (uri?.scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return SOUNDCLOUD_LOGIN_HOSTS.any { host == it || host.endsWith(".$it") }
}

/**
 * Clears only SoundCloud's WebView cookies & storage so disconnecting doesn't
 * disturb the YouTube Music or Spotify sessions in the shared WebView jar.
 */
fun clearSoundCloudWebSession() {
    val cookies = CookieManager.getInstance()
    for (url in SOUNDCLOUD_COOKIE_URLS) {
        val names = cookies.getCookie(url)?.split(";")
            ?.map { it.substringBefore("=").trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        for (name in names) {
            val expired = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
            cookies.setCookie(url, expired)
            cookies.setCookie(url, "$expired; Domain=.soundcloud.com")
        }
    }
    cookies.flush()
    runCatching {
        val storage = WebStorage.getInstance()
        SOUNDCLOUD_COOKIE_URLS.forEach { storage.deleteOrigin(it) }
    }
}

/**
 * In-app SoundCloud sign-in overlay. Hosts the real soundcloud.com/signin page
 * and captures the `oauth_token` session cookie once login completes.
 *
 * Must be hosted as a root overlay outside the hazeSource tree (like [SpotifyLoginScreen]).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SoundCloudLoginScreen(
    onConnected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = browserUserAgent(settings.userAgentString)
                setBackgroundColor(0xFF121212.toInt())
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                webChromeClient = QuietWebChromeClient()
                var sent = false

                fun checkToken(view: WebView) {
                    if (sent) return
                    val cookies = SOUNDCLOUD_COOKIE_URLS
                        .mapNotNull { CookieManager.getInstance().getCookie(it) }
                        .joinToString("; ")
                    val token = cookies.split(";")
                        .map { it.trim() }
                        .firstOrNull { it.startsWith("oauth_token=") }
                        ?.substringAfter("=")
                        ?.takeIf { it.isNotBlank() && it != "deleted" }
                        ?: return
                    sent = true
                    view.visibility = View.GONE
                    onConnected(token)
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean = !isSoundCloudLoginHost(request.url)

                    override fun onPageFinished(view: WebView, url: String?) {
                        canGoBack = view.canGoBack()
                        checkToken(view)
                    }
                }
                webView = this
                loadUrl(SOUNDCLOUD_LOGIN_URL)
            }
        },
        onRelease = { it.destroy() },
    )

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }
}
