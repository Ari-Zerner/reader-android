package com.arizerner.reader

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Downloads new articles while the app is closed, so they're there without a network (Ari, 2026-12-20: "it would be nice
 * if content got downloaded for offline usage like the Gmail app does"). About every two hours, when there's a network and
 * the battery isn't low, an unseen WebView opens /?download=1; the page does the downloading into the storage the app's
 * own WebView reads, then calls ReaderAndroid.downloadDone().
 */
class DownloadJob : JobService() {
    companion object {
        private const val ID = 1

        fun schedule(c: Context) {
            try {
                val jobs = c.getSystemService(JobScheduler::class.java)
                if (jobs.getPendingJob(ID) != null) return   // scheduling again would restart its clock
                jobs.schedule(JobInfo.Builder(ID, ComponentName(c, DownloadJob::class.java))
                    .setPeriodic(2 * 60 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setRequiresBatteryNotLow(true)
                    .setPersisted(true)
                    .build())
            } catch (_: Exception) { }   // offline copies then refresh only while the app is open
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val w = try { WebView(this) } catch (_: Exception) { return false }   // WebView itself is being updated
        web = w
        Web.configure(w)
        // Pictures are picked by screen width (srcset), so give the unseen page the phone's size.
        val m = resources.displayMetrics
        w.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, m.widthPixels, m.heightPixels)
        val finish = Runnable { close(); jobFinished(params, false) }
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun downloadDone() { main.removeCallbacks(finish); main.post(finish) }
            /** Signed out: nothing to download until Ari opens the app. */
            @JavascriptInterface
            fun signedOut() { downloadDone() }
        }, "ReaderAndroid")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = !Web.ours(req.url)
            override fun onReceivedError(view: WebView, req: WebResourceRequest, error: WebResourceError) {
                if (req.isForMainFrame) { main.removeCallbacks(finish); main.post(finish) }
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                main.removeCallbacks(finish); main.post(finish)
                return true   // only this download is lost, not the app
            }
        }
        w.loadUrl(Uri.parse("${Web.ORIGIN}/?download=1").toString())
        main.postDelayed(finish, 5 * 60 * 1000L)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { close(); return false }   // the next period tries again
    override fun onDestroy() { close(); super.onDestroy() }

    private fun close() {
        main.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
    }
}
