package com.weathertower.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Windy 미래 강수 예보 지도(embed.windy.com) 전용 WebView.
 *
 * - HTTPS(embed.windy.com)만 내부에서 열고, 외부 링크(windy.com 등)는 기본 브라우저로 보낸다.
 * - 혼합 콘텐츠(HTTP) 금지, 파일 접근 금지.
 * - JavaScript / DOM storage 허용(Windy 지도·타임라인 동작에 필수).
 * - 지도 드래그·타임라인 조작 중에는 상위 ScrollView 가 터치를 가로채지 않게 막는다.
 */
class WindyWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    interface PageListener {
        fun onWindyPageStarted(url: String?)
        fun onWindyPageFinished(url: String?)
    }

    var pageListener: PageListener? = null

    init {
        setBackgroundColor(Color.parseColor("#0B1220"))
        @Suppress("DEPRECATION")
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        webChromeClient = WebChromeClient()
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                pageListener?.onWindyPageStarted(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageListener?.onWindyPageFinished(url)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return true
                if (url.startsWith(ALLOWED_PREFIX)) return false
                openExternal(url)
                return true
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                val u = url ?: return true
                if (u.startsWith(ALLOWED_PREFIX)) return false
                openExternal(u)
                return true
            }
        }
    }

    private fun openExternal(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /** 지도/타임라인을 만지는 동안 상위 ScrollView 가 터치를 가로채지 않게 한다. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.dispatchTouchEvent(ev)
    }

    companion object {
        const val ALLOWED_PREFIX = "https://embed.windy.com/"
    }
}
