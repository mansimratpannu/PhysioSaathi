package com.physiosaathi.ui.session

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Plays a YouTube video inside the app.
 *
 * YouTube refuses to play for an app that does not say who it is, so the page is asked for with
 * the app's own id as its referrer. Links in the player lead out of the app and do nothing here.
 * It plays at once: opening the tab was the request, and YouTube's cover, which it skips, is
 * mostly a "Watch on YouTube" button.
 */
@SuppressLint("SetJavaScriptEnabled") // the player is JavaScript, and only YouTube's page is ever loaded
@Composable
fun VideoPlayer(videoId: String, onFailed: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val web = remember(videoId) {
        WebView(context).apply {
            // Without a size of its own the page is given a height of nought: the sound plays
            // and the picture is black.
            layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) onFailed()
                }
            }
            loadUrl(
                "https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&playsinline=1&rel=0&fs=0",
                mapOf("Referer" to "https://${context.packageName}"),
            )
        }
    }
    // Leaving the app stops the sound as well as the picture.
    LifecycleResumeEffect(web) {
        web.onResume()
        onPauseOrDispose { web.onPause() }
    }
    DisposableEffect(web) { onDispose { web.destroy() } }
    AndroidView(factory = { web }, modifier = modifier)
}
