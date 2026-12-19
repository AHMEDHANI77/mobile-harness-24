package com.jarves.mh.codebridge.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import com.jarves.mh.R

/**
 * Decisive DeepSeek rendering test: a plain Android Activity hosting one
 * MATCH_PARENT WebView with near-default settings. No Compose, no CodeBridge
 * scripts, diagnostics injection, overlays, custom User-Agent, viewport,
 * layer, or multiple-window policy. Only JavaScript and DOM storage are
 * enabled so the sign-in page can run.
 */
internal object DeepSeekPlainWebViewTestPolicy {
    const val URL = "https://chat.deepseek.com/sign_in"
    const val JAVA_SCRIPT_ENABLED = true
    const val DOM_STORAGE_ENABLED = true
    const val CUSTOM_USER_AGENT = false
    const val CUSTOM_VIEWPORT = false
    const val CUSTOM_LAYER = false
    const val CUSTOM_MULTIPLE_WINDOWS = false
    const val JAVASCRIPT_INTERFACE = false
}

class DeepSeekPlainWebViewTestActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var status: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.codebridge_deepseek_plain_test_title)

        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        status = TextView(this).apply {
            text = DeepSeekPlainWebViewTestPolicy.URL
            textSize = 12f
            setPadding(16, 8, 16, 8)
            maxLines = 1
        }
        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = DeepSeekPlainWebViewTestPolicy.JAVA_SCRIPT_ENABLED
            settings.domStorageEnabled = DeepSeekPlainWebViewTestPolicy.DOM_STORAGE_ENABLED
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    status.text = url
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    status.text = "${view.url.orEmpty()} · $newProgress%"
                }
            }
        }

        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                addView(
                    status,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                addView(webView)
            },
        )
        webView.loadUrl(DeepSeekPlainWebViewTestPolicy.URL)
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.onResume()
            webView.resumeTimers()
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }
}
