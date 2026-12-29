package dev.loomwall.app.render

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.hypot
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.data.ViewportTransform
import dev.loomwall.app.model.ProjectParser
import dev.loomwall.app.model.WallpaperItem
import java.io.File

/**
 * Renders a WallpaperItem inside a WebView hosted on a VirtualDisplay backed by
 * WallpaperService's Surface. Handles render-scale downsampling, pause/resume sync,
 * live property push, and automatic recovery if the WebView render process dies.
 */
class WebWallpaperRenderer(
    private val context: Context,
    private val prefs: PrefsStore,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: WebPresentation? = null
    private var webView: WebView? = null
    private var currentItem: WallpaperItem? = null
    private var lastSurface: Surface? = null
    private var lastWidth: Int = 1080
    private var lastHeight: Int = 2400
    private var isPaused: Boolean = false
    private val touchSlop: Float =
        (ViewConfiguration.get(context).scaledTouchSlop * 1.6f).coerceAtLeast(36f)
    private var touchDownX: Float = 0f
    private var touchDownY: Float = 0f
    private var touchDownTime: Long = 0L
    private var touchMoved: Boolean = false
    private var currentTransform: ViewportTransform = ViewportTransform()
    private val inverseMatrix = Matrix()
    private val scratchPoint = FloatArray(2)

    fun attach(surface: Surface, width: Int, height: Int, item: WallpaperItem) {
        release()
        lastSurface = surface
        lastWidth = width.coerceAtLeast(1)
        lastHeight = height.coerceAtLeast(1)
        currentItem = item

        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val densityDpi = context.resources.displayMetrics.densityDpi.coerceAtLeast(DisplayMetrics.DENSITY_DEFAULT)
        val vd = dm.createVirtualDisplay(
            "LoomWall-${item.id}",
            lastWidth,
            lastHeight,
            densityDpi,
            surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        )
        virtualDisplay = vd

        val scaleFactor = prefs.renderScalePct.coerceIn(10, 100) / 100f
        val renderW = (lastWidth * scaleFactor).toInt().coerceAtLeast(120)
        val renderH = (lastHeight * scaleFactor).toInt().coerceAtLeast(120)
        val pres = WebPresentation(
            context = context,
            display = vd.display,
            item = item,
            screenW = lastWidth,
            screenH = lastHeight,
            renderW = renderW,
            renderH = renderH,
            targetFps = prefs.targetFps,
            audioEnabled = prefs.audioEnabled,
            onReady = { pushProperties() },
            onRendererGone = { rebuild() },
        )
        presentation = pres
        pres.show()
        webView = pres.webView
        applyTransform()
        if (isPaused) setPaused(true)
    }

    fun applyTransform() {
        val item = currentItem ?: return
        val wv = webView ?: return
        val tf = prefs.getWallpaperTransform(item.id)
        currentTransform = tf
        mainHandler.post {
            try {
                applyViewTransform(wv, lastWidth, lastHeight, tf)
            } catch (_: Throwable) {
            }
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        val wv = webView ?: return
        mainHandler.post {
            try {
                if (paused) {
                    wv.evaluateJavascript("if(window.__loomwallSetPaused)window.__loomwallSetPaused(true);", null)
                    wv.onPause()
                } else {
                    wv.onResume()
                    wv.evaluateJavascript("if(window.__loomwallSetPaused)window.__loomwallSetPaused(false);", null)
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun pushProperties() {
        val item = currentItem ?: return
        val wv = webView ?: return
        val props = ProjectParser.parseProps(File(item.dir, "project.json"))
        val overrides = prefs.getWallpaperProps(item.id)
        val payload = ProjectParser.buildUserPropertiesPayload(props, overrides)
        val js = "if(window.wallpaperPropertyListener&&typeof window.wallpaperPropertyListener.applyUserProperties==='function'){window.wallpaperPropertyListener.applyUserProperties($payload);}"
        mainHandler.post {
            try {
                wv.evaluateJavascript(js, null)
            } catch (_: Throwable) {
            }
        }
    }

    fun updateAudioSetting(enabled: Boolean) {
        val wv = webView ?: return
        mainHandler.post {
            try {
                wv.evaluateJavascript("if(window.__loomwallSetAudioEnabled)window.__loomwallSetAudioEnabled(${if (enabled) "true" else "false"});", null)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Forwards ONLY clean single-finger taps from WallpaperService to the offscreen WebView.
     * Launcher page swipes, pulls, long-presses, and multi-finger pinches are strictly ignored
     * so scrolling on the home screen can NEVER drag, scroll, or shift the wallpaper.
     * Tap coordinates are mapped through the inverse viewport transform matrix so interactive
     * wallpapers stay accurate at any zoom/offset/rotation angle.
     */
    fun dispatchTouchEvent(event: MotionEvent) {
        val wv = webView ?: return
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val pt = mapToWebViewCoords(event.x, event.y)
            touchDownX = pt.first
            touchDownY = pt.second
            touchDownTime = event.eventTime
            touchMoved = false
            return
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
            touchMoved = true
            return
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!touchMoved) {
                val pt = mapToWebViewCoords(event.x, event.y)
                if (hypot(pt.first - touchDownX, pt.second - touchDownY) > touchSlop) {
                    touchMoved = true
                }
            }
            return
        }
        if (action == MotionEvent.ACTION_UP) {
            val elapsed = event.eventTime - touchDownTime
            val pt = mapToWebViewCoords(event.x, event.y)
            val isTap = !touchMoved &&
                elapsed in 0L..380L &&
                hypot(pt.first - touchDownX, pt.second - touchDownY) <= touchSlop
            touchMoved = true
            if (!isTap) return

            val tapX = touchDownX
            val tapY = touchDownY
            val downTime = event.downTime
            val upTime = event.eventTime
            val meta = event.metaState
            mainHandler.post {
                val evDown = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, tapX, tapY, meta)
                val evUp = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, tapX, tapY, meta)
                try {
                    wv.dispatchTouchEvent(evDown)
                    wv.dispatchTouchEvent(evUp)
                } catch (_: Throwable) {
                } finally {
                    evDown.recycle()
                    evUp.recycle()
                }
            }
        }
    }

    private fun mapToWebViewCoords(screenX: Float, screenY: Float): Pair<Float, Float> {
        val tf = currentTransform
        if (!tf.isIdentity && lastWidth > 0 && lastHeight > 0) {
            val m = Matrix()
            val px = lastWidth / 2f
            val py = lastHeight / 2f
            m.postTranslate(-px, -py)
            m.postScale(tf.scale, tf.scale)
            m.postRotate(tf.rotation)
            m.postTranslate(px + tf.offsetX * lastWidth, py + tf.offsetY * lastHeight)
            if (m.invert(inverseMatrix)) {
                scratchPoint[0] = screenX
                scratchPoint[1] = screenY
                inverseMatrix.mapPoints(scratchPoint)
                return scratchPoint[0] to scratchPoint[1]
            }
        }
        return screenX to screenY
    }

    private fun rebuild() {
        val s = lastSurface ?: return
        val item = currentItem ?: return
        mainHandler.postDelayed({
            try {
                if (s.isValid) attach(s, lastWidth, lastHeight, item)
            } catch (_: Throwable) {
            }
        }, 400)
    }

    fun release() {
        try {
            webView?.let { wv ->
                wv.evaluateJavascript("if(window.__loomwallSetPaused)window.__loomwallSetPaused(true);", null)
                wv.stopLoading()
                wv.loadUrl("about:blank")
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        } catch (_: Throwable) {
        }
        webView = null
        try {
            presentation?.dismiss()
        } catch (_: Throwable) {
        }
        presentation = null
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null
    }

    private class WebPresentation(
        context: Context,
        display: Display,
        private val item: WallpaperItem,
        private val screenW: Int,
        private val screenH: Int,
        private val renderW: Int,
        private val renderH: Int,
        private val targetFps: Int,
        private val audioEnabled: Boolean,
        private val onReady: () -> Unit,
        private val onRendererGone: () -> Unit,
    ) : Presentation(context, display) {

        var webView: WebView? = null
            private set

        @SuppressLint("SetJavaScriptEnabled")
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
            }

            val dm = context.resources.displayMetrics
            val viewScale = (renderW.toFloat() / screenW.toFloat()) * dm.density
            val wv = WebView(context)
            wv.layoutParams = FrameLayout.LayoutParams(screenW, screenH, Gravity.CENTER)
            configureWebView(
                wv = wv,
                item = item,
                targetFps = targetFps,
                audioEnabled = audioEnabled,
                renderWidthPx = renderW,
                renderHeightPx = renderH,
                viewportScaleDensity = viewScale,
                onReady = onReady,
                onRendererGone = onRendererGone,
            )

            root.addView(wv)
            setContentView(root)
            webView = wv
            wv.loadUrl("https://${item.virtualHost}/${item.entryFile}")
        }
    }

    companion object {
        fun applyViewTransform(wv: View, containerW: Int, containerH: Int, tf: ViewportTransform) {
            val clean = tf.sanitized()
            if (containerW > 0 && containerH > 0) {
                wv.pivotX = containerW / 2f
                wv.pivotY = containerH / 2f
                wv.translationX = clean.offsetX * containerW
                wv.translationY = clean.offsetY * containerH
            }
            wv.scaleX = clean.scale
            wv.scaleY = clean.scale
            wv.rotation = clean.rotation
        }

        @SuppressLint("SetJavaScriptEnabled")
        fun configureWebView(
            wv: WebView,
            item: WallpaperItem,
            targetFps: Int,
            audioEnabled: Boolean,
            renderWidthPx: Int = 0,
            renderHeightPx: Int = 0,
            viewportScaleDensity: Float = 0f,
            onReady: () -> Unit,
            onRendererGone: () -> Unit,
            onConsoleError: ((String) -> Unit)? = null,
        ) {
            val dm = wv.context.resources.displayMetrics
            val effW = if (renderWidthPx > 0) renderWidthPx else dm.widthPixels
            val effH = if (renderHeightPx > 0) renderHeightPx else dm.heightPixels
            val effScale = if (viewportScaleDensity > 0f) viewportScaleDensity else dm.density

            val interceptor = WebAssetInterceptor(
                item = item,
                targetFps = targetFps,
                audioEnabled = audioEnabled,
                renderWidthPx = effW,
                renderHeightPx = effH,
                density = effScale,
            )
            val isDebuggable = (wv.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (isDebuggable) {
                try { WebView.setWebContentsDebuggingEnabled(true) } catch (_: Throwable) {}
            }
            wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            wv.setBackgroundColor(Color.parseColor("#0A0E18"))
            wv.isVerticalScrollBarEnabled = false
            wv.isHorizontalScrollBarEnabled = false
            wv.overScrollMode = View.OVER_SCROLL_NEVER
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            wv.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                    if (msg != null && msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        onConsoleError?.invoke("${msg.message()} (${msg.lineNumber()})")
                    }
                    return true
                }
            }
            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? = interceptor.intercept(request?.url)

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == false && error != null) {
                        onConsoleError?.invoke("资源加载失败: ${request.url.lastPathSegment} (${error.description})")
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    wv.onResume()
                    wv.resumeTimers()
                    wv.evaluateJavascript("window.dispatchEvent(new Event('resize'));", null)
                    wv.postDelayed({
                        try {
                            wv.evaluateJavascript("window.dispatchEvent(new Event('resize'));", null)
                        } catch (_: Throwable) {}
                    }, 300)
                    onReady()
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    onRendererGone()
                    return true
                }
            }
        }
    }
}
