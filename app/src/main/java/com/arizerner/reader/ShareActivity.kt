package com.arizerner.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity

/**
 * Android's Share menu → Reader (Ari, keel-chat #reader 3962). Loads the site's share target (/?url=…&text=…&title=…, the
 * same one the manifest's share_target uses), so the page's own takeShare() saves it wherever the server puts shared links
 * (since 63eed8a, the feed's "Added by you" source). The page reports back through window.ReaderAndroid; this screen shows
 * the page's message ("Added to your feed") for a moment and closes, so Ari is back in the app the link was shared from. Its own task (taskAffinity="", noHistory, not in Recents), so Back or closing never lands in Reader.
 */
class ShareActivity : ComponentActivity() {
    private lateinit var web: WebView
    private val main = Handler(Looper.getMainLooper())
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(4000)
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(500)
        if (intent.action != Intent.ACTION_SEND || text.isBlank()) { toast("Nothing to save"); finish(); return }
        web = Web.create(this)
        web.addJavascriptInterface(Bridge(), "ReaderAndroid")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                if (Web.ours(req.url) && req.url.path != "/auth/login") return false
                openApp(); return true   // anything else (signing in, a link) belongs in the app proper
            }
        }
        val url = Uri.parse("${Web.ORIGIN}/").buildUpon()
            .appendQueryParameter("text", text)
            .apply { if (subject.isNotBlank()) appendQueryParameter("title", subject) }
            .build()
        web.loadUrl(url.toString())
        main.postDelayed({ finishWith("Couldn't reach Reader; try again") }, 25_000)   // offline or the page never answered
    }

    override fun onDestroy() { main.removeCallbacksAndMessages(null); if (::web.isInitialized) web.destroy(); super.onDestroy() }

    private fun toast(m: String) = Toast.makeText(applicationContext, m, Toast.LENGTH_SHORT).show()

    private fun finishWith(m: String, delay: Long = 0) {
        if (done) return
        done = true
        toast(m)
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ finish() }, delay)
    }

    private fun openApp() {
        if (done) return
        done = true
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun fromOurSite(): Boolean = Web.ours(Uri.parse(web.url ?: ""))

    inner class Bridge {
        /** The page saved the link (or couldn't): show it briefly, then back to the sharing app. */
        @JavascriptInterface
        fun shareDone(ok: Boolean, message: String) {
            main.post { if (fromOurSite()) finishWith(message.take(120), if (ok) 900 else 2500) }
        }

        /** The page is asking Ari something (e.g. "Follow this site?" and its folder): keep the screen up instead of
         *  timing out; shareDone still closes it once Ari answers. */
        @JavascriptInterface
        fun waitForAnswer() {
            main.post { if (fromOurSite() && !done) main.removeCallbacksAndMessages(null) }
        }

        /** Not signed in to the app yet: open Reader to sign in (the share itself is dropped; Ari shares again). */
        @JavascriptInterface
        fun signedOut() {
            main.post {
                if (!fromOurSite() || done) return@post
                Toast.makeText(applicationContext, "Sign in to Reader, then share again", Toast.LENGTH_LONG).show()
                openApp()
            }
        }
    }
}
