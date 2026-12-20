package com.arizerner.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Reader for Android (Ari, keel-chat #reader 3962, 2026-11-21: "give me an app so I get the share feature"): a thin shell
 * around https://reader.arizerner.com. The screens come from the server, so UI changes go live with deploy.sh and no
 * reinstall. The shell adds what the installed site couldn't: a real entry in Android's Share menu (ShareActivity), other
 * sites opening in the real browser, and self-update (Updater).
 *
 * Signing in (copied from Tasks): Google refuses OAuth inside a WebView, so "Sign in with Google" opens the browser at
 * /auth/login?app=1. After Google, the server hands back a one-time link (intent://app-signin?t=… for this package), which
 * opens here; the token goes into the page's fragment (/app-signin#t=…), and the page trades it for this WebView's own
 * session cookie, so the token never travels in a request line.
 */
class MainActivity : ComponentActivity() {
    companion object { const val HOST = Web.HOST; const val ORIGIN = Web.ORIGIN }
    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = Web.create(this)
        DownloadJob.schedule(this)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (Web.ours(u)) {
                    // Google sign-in can't run in a WebView: do it in the browser, which hands back a one-time app link.
                    if (u.path == "/auth/login") { Web.openInBrowser(this@MainActivity, Uri.parse("$ORIGIN/auth/login?app=1")); return true }
                    return false
                }
                // The hand-off link can land here instead of in the browser: handle our own intent:// / scheme link in
                // place, never as an outside app.
                if (u.scheme == "intent" || u.scheme == Web.SCHEME) {
                    try {
                        val i = if (u.scheme == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, u)
                        if (i.`package` == null || i.`package` == packageName) urlFor(Intent(Intent.ACTION_VIEW, i.data))?.let { view.loadUrl(it) }
                    } catch (_: Exception) { }
                    return true
                }
                Web.openOutside(this@MainActivity, u)
                return true
            }
        }
        // The page's Share button opens Android's share sheet (Ari, #reader 7851: "The share button should open the share
        // dialog rather than copy the link"); a WebView has no navigator.share. Only our own page may call it.
        web.addJavascriptInterface(ShareBridge(), "ReaderAndroid")
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack()
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
            }
        })
        // Recreated (e.g. the system switched dark mode): stay on the same page. Opened by a link: go there.
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(urlFor(intent) ?: "$ORIGIN/")
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); web.saveState(outState) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        urlFor(intent)?.let { web.loadUrl(it) }
    }

    override fun onResume() { super.onResume(); web.onResume(); Updater.check(this) }
    override fun onPause() { web.onPause(); CookieManager.getInstance().flush(); super.onPause() }   // ShareActivity reads the same session
    override fun onStop() { super.onStop(); Updater.installIfReady(this) }
    override fun onDestroy() { web.destroy(); super.onDestroy() }

    inner class ShareBridge {
        @JavascriptInterface
        fun share(title: String?, url: String?) {
            runOnUiThread {
                val page = web.url?.let(Uri::parse)
                val link = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                if (page == null || !Web.ours(page) || link == null) return@runOnUiThread
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                if (!title.isNullOrBlank()) send.putExtra(Intent.EXTRA_SUBJECT, title.take(300)).putExtra(Intent.EXTRA_TITLE, title.take(300))
                startActivity(Intent.createChooser(send, null))
            }
        }
    }

    /** Where a VIEW intent should land: the sign-in hand-off, or a reader.arizerner.com link. */
    private fun urlFor(i: Intent?): String? {
        if (i?.action != Intent.ACTION_VIEW) return null
        val d = i.data ?: return null
        Web.signinToken(d)?.let { t -> return if (t.isEmpty()) "$ORIGIN/" else "$ORIGIN/app-signin#t=$t" }
        return d.takeIf { Web.ours(it) }?.toString()
    }
}
