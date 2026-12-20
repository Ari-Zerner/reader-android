package com.arizerner.reader

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** What MainActivity and ShareActivity share: the WebView's settings, edge-to-edge insets, and leaving the app for links. */
object Web {
    const val HOST = "reader.arizerner.com"
    const val ORIGIN = "https://$HOST"
    const val SCHEME = "com.arizerner.reader"   // the sign-in hand-off's own scheme (intent://app-signin?t=…)

    fun ours(u: Uri) = u.scheme == "https" && u.host == HOST

    /** A WebView filling the activity, padded clear of the status bar, navigation and keyboard, in the system's mode. */
    fun create(a: Activity): WebView {
        val web = WebView(a)
        val night = (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val root = FrameLayout(a).apply { setBackgroundColor(if (night) 0xFF151614.toInt() else 0xFFF7F6F2.toInt()); addView(web) }
        a.setContentView(root)
        WindowCompat.getInsetsController(a.window, root).run { isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        configure(web)
        return web
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView) = with(web.settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        textZoom = 100   // the page's own sizes, as in Chrome
        userAgentString = "$userAgentString ReaderAndroid"
    }

    /** Open in the phone's browser even for our own host (this app's link filter would otherwise route it back here). */
    fun openInBrowser(a: Activity, u: Uri) {
        val i = Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val browsers = a.packageManager.queryIntentActivities(probe, 0).map { it.activityInfo.packageName }.filter { it != a.packageName }
        val def = a.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val pick = def?.takeIf { it in browsers } ?: browsers.firstOrNull { it == "com.android.chrome" } ?: browsers.firstOrNull()
        if (pick != null) i.setPackage(pick)
        try { a.startActivity(i) } catch (_: Exception) { openOutside(a, u) }
    }

    /** Other sites (an article's original, Like, comments) open in the real browser or the app that owns them. */
    fun openOutside(a: Activity, u: Uri) {
        try { a.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
    }

    /** The hand-off token from Chrome's Google sign-in, if this is that link; checked against the hub's token alphabet. */
    fun signinToken(d: Uri?): String? {
        d ?: return null
        val isHandoff = (d.scheme == SCHEME && d.host == "app-signin") || (ours(d) && d.path == "/app-signin")
        if (!isHandoff) return null
        val t = d.getQueryParameter("t") ?: return ""
        return if (Regex("[A-Za-z0-9_-]{20,100}").matches(t)) t else ""
    }
}
