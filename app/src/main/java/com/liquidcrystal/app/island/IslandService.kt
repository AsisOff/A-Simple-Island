package com.liquidcrystal.app.island

import android.app.Service
import android.content.Context
import com.liquidcrystal.app.data.AppLanguage
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View.MeasureSpec
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.liquidcrystal.app.MainActivity
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.ui.LiquidTheme
import com.liquidcrystal.app.ui.rememberAppearance

/**
 * Hosts the floating island. Geometry (v2.0, device-tuned):
 * horizontally locked to the exact screen center (Gravity.CENTER_HORIZONTAL,
 * x=0), vertically at the topmost safe position (status bar / cutout +
 * user top margin). Recomputed on configuration change (rotation) without
 * restarting. No window blur: the backdrop stays nítido; the glass is a
 * translucent surface.
 */
class IslandService : Service() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    private var windowManager: WindowManager? = null
    private var windowView: android.view.View? = null
    private var params: WindowManager.LayoutParams? = null
    private var owner: SimpleOwner? = null
    private lateinit var prefs: Prefs

    private class SimpleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore: ViewModelStore = ViewModelStore()
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
        fun create() {
            controller.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        fun destroy() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            viewModelStore.clear()
        }
    }

    /** Top Y in px: below status bar and below the camera cutout, plus user offset. */
    private fun computeTopPx(): Int {
        if (prefs.cameraIslandMode) return 0
        val density = resources.displayMetrics.density
        val statusBarPx = resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it != 0) resources.getDimensionPixelSize(it) else (24 * density).toInt() }
        var cutoutBottomPx = 0
        if (Build.VERSION.SDK_INT >= 28) {
            @Suppress("DEPRECATION")
            val cutout = windowManager?.defaultDisplay?.cutout
            cutout?.boundingRects?.forEach { rect ->
                // In portrait the (centered) hole is at the top; in landscape it
                // moves to a side, where its bottom is ~0 in this rotation's frame.
                // boundingRects are already in the current rotation's coordinates.
                if (rect.top < statusBarPx + rect.height()) {
                    cutoutBottomPx = maxOf(cutoutBottomPx, rect.bottom)
                }
            }
        }
        val base = maxOf(statusBarPx, cutoutBottomPx)
        // Topmost allowed position: safe area + configurable top margin (0..3 dp).
        return (base + prefs.topMarginDp * density).toInt().coerceAtLeast(0)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        if (!Settings.canDrawOverlays(this) || !prefs.islandEnabled) {
            stopSelf()
            return
        }
        val wm = getSystemService(WindowManager::class.java)
        windowManager = wm
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0 // locked: exact horizontal center on every rotation
            y = computeTopPx()
            layoutInDisplayCutoutMode = if (prefs.cameraIslandMode)
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        params = lp
        val lifecycleOwner = SimpleOwner().also { it.create() }
        owner = lifecycleOwner
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                // Recompose theme when any setting changes in MainActivity (§6.1).
                prefs.changeTick.value
                val appearance = rememberAppearance(prefs)
                // Top margin is previewed live by the slider (no disk write per
                // frame), so reposition from the state value, throttled.
                LaunchedEffect(Unit) {
                    var last = 0L
                    snapshotFlow { prefs.topMarginDp }.collect {
                        val now = SystemClock.elapsedRealtime()
                        if (now - last >= 120) {
                            last = now
                            reposition()
                        }
                    }
                }
                LiquidTheme(appearance) {
                    IslandContent(
                        prefs = prefs,
                        fallbackAccent = appearance.accent,
                        onOpenMain = {
                            val i = Intent(this@IslandService, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            runCatching { startActivity(i) }
                        },
                    )
                }
            }
        }
        val view = IslandHostView(this).apply {
            // Owners live on the window root: Compose resolves the recomposer
            // from the topmost view, not from the inner ComposeView.
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            addView(
                compose,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        windowView = view
        try {
            // A Service is a process singleton: startService() only re-delivers
            // onStartCommand. addView runs once per instance, so one window.
            wm.addView(view, lp)
            isRunning = true
        } catch (_: Throwable) {
            stopSelf()
        }
    }

    private fun reposition() {
        val lp = params ?: return
        val wm = windowManager ?: return
        val view = windowView ?: return
        lp.x = 0
        lp.y = computeTopPx()
        lp.layoutInDisplayCutoutMode = if (prefs.cameraIslandMode)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        runCatching { wm.updateViewLayout(view, lp) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation: CENTER_HORIZONTAL keeps it centered; recompute the safe top
        // for the new orientation (cutout moves to a side in landscape).
        reposition()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.get(this).islandEnabled || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_REPOSITION) reposition()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        val wm = windowManager
        val view = windowView
        if (wm != null && view != null) runCatching { wm.removeView(view) }
        owner?.destroy()
        windowView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_REPOSITION = "com.liquidcrystal.app.REPOSITION"

        /** True while the overlay window is attached: lets MainActivity reconcile on resume. */
        @Volatile
        var isRunning = false
            private set

        fun start(context: android.content.Context) {
            if (!Settings.canDrawOverlays(context)) return
            if (!Prefs.get(context).islandEnabled) return
            // Service.onCreate runs once per instance; repeat startService only
            // delivers onStartCommand, so this cannot create a second window.
            runCatching { context.startService(Intent(context, IslandService::class.java)) }
        }

        fun stop(context: android.content.Context) {
            runCatching { context.stopService(Intent(context, IslandService::class.java)) }
        }

        /** Re-read prefs (offset/blur) and re-center without recreating the window. */
        fun reposition(context: android.content.Context) {
            val prefs = Prefs.get(context)
            if (!prefs.islandEnabled || !Settings.canDrawOverlays(context)) {
                stop(context)
                return
            }
            if (isRunning) {
                runCatching {
                    context.startService(
                        Intent(context, IslandService::class.java).setAction(ACTION_REPOSITION),
                    )
                }
            } else {
                start(context)
            }
        }
    }
}

/**
 * Overlay host that ignores the platform's WRAP_CONTENT pre-measure cap.
 *
 * ViewRootImpl first measures a WRAP_CONTENT window at config_prefDialogWidth
 * (320dp) and only retries wider if the root reports MEASURED_STATE_TOO_SMALL
 * (AndroidComposeView never does), so the expanded panel would stay clamped to
 * 792px on this 396dpi device and be scaled/clipped. Our content wraps itself
 * (compact pill or panel width), so measuring against the screen width is safe.
 */
private class IslandHostView(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) {
            MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.AT_MOST)
        } else {
            widthMeasureSpec
        }
        super.onMeasure(width, heightMeasureSpec)
    }
}
