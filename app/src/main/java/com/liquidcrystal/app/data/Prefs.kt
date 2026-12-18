package com.liquidcrystal.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/** Background appearance. Pure black is meant for OLED/AMOLED panels. */
enum class BackgroundMode(val key: String) {
    DARK("dark"),
    LIGHT("light"),
    PURE_BLACK("pure_black"),
    SYSTEM("system");

    companion object {
        fun from(key: String?): BackgroundMode? = entries.firstOrNull { it.key == key }
    }
}

/** Where the accent/surface colors come from. */
enum class ColorSource(val key: String) {
    APP("app"),
    SYSTEM("system"),
    WALLPAPER("wallpaper"),
    IMAGE("image");

    companion object {
        fun from(key: String?): ColorSource? = entries.firstOrNull { it.key == key }
    }
}

/** Where the text family comes from. */
enum class TypographySource(val key: String) {
    APP("app"),
    SYSTEM("system");

    companion object {
        fun from(key: String?): TypographySource? = entries.firstOrNull { it.key == key }
    }
}

/**
 * SharedPreferences-backed settings. Deliberately no DataStore dependency.
 *
 * One instance per process: MainActivity and IslandService share the same
 * Compose state, so a setting change reaches the island without a restart
 * and without duplicate preference listeners.
 */
class Prefs private constructor(context: Context) {
    private val appContext: Context = context.applicationContext
    private val sp: SharedPreferences =
        appContext.getSharedPreferences("liquid_crystal", Context.MODE_PRIVATE)

    companion object {
        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context.applicationContext).also { instance = it }
            }
    }

    /**
     * Single source of truth for live updates: increments on ANY preference
     * write (registered listener, no per-setter wiring). Composables that
     * read this state recompose immediately when a setting changes, so the
     * island (service composition) stays in sync with MainActivity.
     */
    val changeTick = mutableStateOf(0)
    private val tickListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        changeTick.value++
    }

    /** Bumped when the system wallpaper changes: wallpaper-derived colors refresh. */
    val wallpaperTick = mutableIntStateOf(0)
    private val wallpaperReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            wallpaperTick.value++
        }
    }

    init {
        sp.registerOnSharedPreferenceChangeListener(tickListener)
        // Protected system broadcast: only the system can send it.
        ContextCompat.registerReceiver(
            appContext,
            wallpaperReceiver,
            IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    fun addChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(l)

    fun removeChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(l)

    // ---------------------------------------------------------------------
    // Transient slider values (drag preview).
    //
    // A slider writes here on every frame instead of to SharedPreferences:
    // every getter in the process - settings labels, theme, island - reads the
    // preview first, so the UI follows the finger with zero disk writes.
    // [persistLive] stores the final value and drops the preview on release.
    // ---------------------------------------------------------------------
    private val liveValues = mutableStateMapOf<String, Float>()

    fun preview(key: String, value: Float) { liveValues[key] = value }

    private fun liveFloat(key: String, persisted: Float): Float = liveValues[key] ?: persisted

    /** Persists the previewed value of [key] and returns to the stored value. */
    fun persistLive(key: String) {
        val v = liveValues[key] ?: return
        when (key) {
            "crystal" -> crystalIntensity = v
            "reflection" -> reflectionIntensity = v
            "edge_brightness" -> edgeBrightness = v
            "corner_radius_dp" -> cornerRadiusDp = v
            "island_scale" -> islandScale = v
            "top_margin_dp" -> topMarginDp = v
            "crystal_transparency" -> crystalTransparency = v
            "custom_bg_opacity" -> customBgOpacity = v
            "custom_bg_darken" -> customBgDarken = v
            "custom_bg_blur" -> customBgBlur = v
            "motion_speed" -> motionSpeed = v
            "motion_damping" -> motionDamping = v
            "close_timeout_sec" -> closeTimeoutSec = v
            "paused_grace_sec" -> pausedGraceSec = v
            "buffering_grace_sec" -> bufferingGraceSec = v
            "auto_collapse_sec" -> autoCollapseSec = v
        }
        liveValues.remove(key)
    }

    var islandEnabled: Boolean
        get() = sp.getBoolean("island_enabled", true)
        set(v) = sp.edit().putBoolean("island_enabled", v).apply()

    var startAtBoot: Boolean
        get() = sp.getBoolean("start_at_boot", false)
        set(v) = sp.edit().putBoolean("start_at_boot", v).apply()

    /** Appearance: dark, light, pure black (AMOLED), or system. Old `dark` bool is still honoured. */
    var backgroundMode: BackgroundMode
        get() = sp.getString("bg_mode", null)?.let(BackgroundMode::from)
            ?: if (sp.getBoolean("dark", true)) BackgroundMode.DARK else BackgroundMode.LIGHT
        set(v) {
            sp.edit().putString("bg_mode", v.key).putBoolean("dark", v != BackgroundMode.LIGHT).apply()
            changeTick.value++ // apply() listener is async; UI/island must update now
        }

    val darkTheme: Boolean get() = when (backgroundMode) {
        BackgroundMode.LIGHT -> false
        BackgroundMode.DARK, BackgroundMode.PURE_BLACK -> true
        BackgroundMode.SYSTEM -> (appContext.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    val pureBlack: Boolean get() = backgroundMode == BackgroundMode.PURE_BLACK

    var colorSource: ColorSource
        get() = ColorSource.from(sp.getString("color_source", null)) ?: ColorSource.APP
        set(v) = sp.edit().putString("color_source", v.key).apply()

    var typographySource: TypographySource
        get() = TypographySource.from(sp.getString("type_source", null)) ?: TypographySource.APP
        set(v) = sp.edit().putString("type_source", v.key).apply()

    /** Private copy of the user-selected image (filesDir), "" = none. */
    var customImage: String
        get() = sp.getString("custom_image", "") ?: ""
        set(v) = sp.edit().putString("custom_image", v).apply()

    /**
     * Bumped whenever [customImage]'s file is replaced (the path never changes):
     * decoded-image caches key on it so the new photo appears immediately.
     */
    var customImageStamp: Long
        get() = sp.getLong("custom_image_stamp", 0L)
        set(v) = sp.edit().putLong("custom_image_stamp", v).apply()

    /** Palette extracted from [customImage]: primary,secondary,tertiary ARGB. */
    var imagePalette: IntArray?
        get() = sp.getString("img_palette", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.toIntArray()
        set(v) = sp.edit().apply {
            if (v == null) remove("img_palette") else putString("img_palette", v.joinToString(","))
        }.apply()

    var customImageAsBackground: Boolean
        get() = sp.getBoolean("custom_image_bg", false)
        set(v) = sp.edit().putBoolean("custom_image_bg", v).apply()

    var customBgOpacity: Float
        get() = liveFloat("custom_bg_opacity", sp.getFloat("custom_bg_opacity", 0.35f))
        set(v) = sp.edit().putFloat("custom_bg_opacity", v).apply()

    var customBgDarken: Float
        get() = liveFloat("custom_bg_darken", sp.getFloat("custom_bg_darken", 0.45f))
        set(v) = sp.edit().putFloat("custom_bg_darken", v).apply()

    /** Blur radius in dp; applied only where the platform supports RenderEffect (API 31+). */
    var customBgBlur: Float
        get() = liveFloat("custom_bg_blur", sp.getFloat("custom_bg_blur", 0f))
        set(v) = sp.edit().putFloat("custom_bg_blur", v).apply()

    /** true = fit (letterbox), false = crop. */
    var customBgFit: Boolean
        get() = sp.getBoolean("custom_bg_fit", false)
        set(v) = sp.edit().putBoolean("custom_bg_fit", v).apply()

    /** 0.15f..0.95f alpha for crystal surfaces. */
    var crystalIntensity: Float
        get() = liveFloat("crystal", sp.getFloat("crystal", 0.55f))
        set(v) = sp.edit().putFloat("crystal", v).apply()

    /** Animation multiplier 0=off, 1=normal. */
    var animationScale: Float
        get() = sp.getFloat("anim", 1f)
        set(v) = sp.edit().putFloat("anim", v).apply()

    /** Accent ARGB chosen by the user. */
    var accentColor: Int
        get() = sp.getInt("accent", 0xFF22D3EE.toInt())
        set(v) = sp.edit().putInt("accent", v).apply()

    var adaptToArtwork: Boolean
        get() = sp.getBoolean("adapt_art", true)
        set(v) = sp.edit().putBoolean("adapt_art", v).apply()

    /** Island width scale 0.8..1.3 */
    var islandScale: Float
        get() = liveFloat("island_scale", sp.getFloat("island_scale", 1f))
        set(v) = sp.edit().putFloat("island_scale", v).apply()

    var islandX: Int
        get() = sp.getInt("island_x", -1)
        set(v) = sp.edit().putInt("island_x", v).apply()

    var islandY: Int
        get() = sp.getInt("island_y", 120)
        set(v) = sp.edit().putInt("island_y", v).apply()

    /** Top margin above the safe area (status bar / cutout), 0..3 dp. */
    var topMarginDp: Float
        get() = liveFloat("top_margin_dp", sp.getFloat("top_margin_dp", 0f))
        set(v) = sp.edit().putFloat("top_margin_dp", v).apply()

    /** 0..1: fraction of the default glass surface alpha. 1 = default (translucent). */
    var crystalTransparency: Float
        get() = liveFloat("crystal_transparency", sp.getFloat("crystal_transparency", 1f))
        set(v) = sp.edit().putFloat("crystal_transparency", v).apply()

    /** When true, a new PLAYING session auto-expands the island. Default false. */
    var autoExpandOnPlayback: Boolean
        get() = sp.getBoolean("auto_expand_on_playback", false)
        set(v) = sp.edit().putBoolean("auto_expand_on_playback", v).apply()

    /** Seconds after session fully stops before hiding the island. Default 1.5. */
    var closeTimeoutSec: Float
        get() = liveFloat("close_timeout_sec", sp.getFloat("close_timeout_sec", 1.5f))
        set(v) = sp.edit().putFloat("close_timeout_sec", v).apply()

    /** Grace period (seconds) while paused before hiding. Default 10. */
    var pausedGraceSec: Float
        get() = liveFloat("paused_grace_sec", sp.getFloat("paused_grace_sec", 10f))
        set(v) = sp.edit().putFloat("paused_grace_sec", v).apply()

    /** Grace period (seconds) while buffering. Default 2. */
    var bufferingGraceSec: Float
        get() = liveFloat("buffering_grace_sec", sp.getFloat("buffering_grace_sec", 2f))
        set(v) = sp.edit().putFloat("buffering_grace_sec", v).apply()

    /** Seconds the island stays auto-expanded without interaction. Default 4. */
    var autoCollapseSec: Float
        get() = liveFloat("auto_collapse_sec", sp.getFloat("auto_collapse_sec", 4f))
        set(v) = sp.edit().putFloat("auto_collapse_sec", v).apply()

    /** When true, the island hides while a game/video app is on top (opt-in, requires usage access). */
    var detectGameVideo: Boolean
        get() = sp.getBoolean("detect_game_video", false)
        set(v) = sp.edit().putBoolean("detect_game_video", v).apply()

    /** 0..1 specular reflection strength on the glass surface. */
    var reflectionIntensity: Float
        get() = liveFloat("reflection", sp.getFloat("reflection", 0.55f))
        set(v) = sp.edit().putFloat("reflection", v).apply()

    /** 0..1 rim/edge brightness of the capsule outline. */
    var edgeBrightness: Float
        get() = liveFloat("edge_brightness", sp.getFloat("edge_brightness", 0.6f))
        set(v) = sp.edit().putFloat("edge_brightness", v).apply()

    /** Expanded panel corner radius (dp), 20..44. Compact is always a pill. */
    var cornerRadiusDp: Float
        get() = liveFloat("corner_radius_dp", sp.getFloat("corner_radius_dp", 32f))
        set(v) = sp.edit().putFloat("corner_radius_dp", v).apply()

    /** Spring damping ratio for expand morph, 0.80..1.0 (0.92 = subtle settle). */
    var motionDamping: Float
        get() = sp.getFloat("motion_damping", 0.92f)
        set(v) = sp.edit().putFloat("motion_damping", v).apply()

    /** Morph speed multiplier (0.5 = slow, 1.5 = fast); 1.0 = 400 ms reference. */
    var motionSpeed: Float
        get() = sp.getFloat("motion_speed", 1f)
        set(v) = sp.edit().putFloat("motion_speed", v).apply()

    /** Experimental spring timing engine (comparison only; Origin curves are the default). */
    var experimentalSpring: Boolean
        get() = sp.getBoolean("motion_spring", false)
        set(v) = sp.edit().putBoolean("motion_spring", v).apply()

    val effectiveMotionSpeed: Float
        get() = liveFloat("motion_speed", motionSpeed).coerceIn(0.5f, 1.5f)

    val effectiveMotionDamping: Float
        get() = liveFloat("motion_damping", motionDamping).coerceIn(0.80f, 1f)

    var vibrations: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()

    /** Package the user pinned in the expanded island, "" = automatic. */
    var pinnedPackage: String
        get() = sp.getString("pinned_pkg", "") ?: ""
        set(v) { sp.edit().putString("pinned_pkg", v).apply(); changeTick.value++ }

    /** Manually added player packages (kept even when no active session). */
    var manualPlayerPackages: Set<String>
        get() = sp.getStringSet("manual_player_pkgs", emptySet()) ?: emptySet()
        set(v) { sp.edit().putStringSet("manual_player_pkgs", v).apply(); changeTick.value++ }

    /** Experimental: pure-black island aligned to the camera cutout. */
    var cameraIslandMode: Boolean
        get() = sp.getBoolean("camera_island", false)
        set(v) { sp.edit().putBoolean("camera_island", v).apply(); changeTick.value++ }

    var hiddenPackages: Set<String>
        get() = sp.getStringSet("hidden_pkgs", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("hidden_pkgs", v).apply()

    var favoriteUris: Set<String>
        get() = sp.getStringSet("fav_uris", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("fav_uris", v).apply()

    /** SAF-imported audio URIs (persisted via takePersistableUriPermission). */
    var importedUris: List<String>
        get() = sp.getString("imported_uris", "")!!.split("\n").filter { it.isNotBlank() }
        set(v) = sp.edit().putString("imported_uris", v.joinToString("\n")).apply()

    // Last local playback for restore (position/index only; never auto-plays).
    var lastQueue: List<String>
        get() = sp.getString("last_queue", "")!!.split("\n").filter { it.isNotBlank() }
        set(v) = sp.edit().putString("last_queue", v.joinToString("\n")).apply()

    var lastQueueIndex: Int
        get() = sp.getInt("last_queue_index", 0)
        set(v) = sp.edit().putInt("last_queue_index", v).apply()

    var lastQueuePositionMs: Long
        get() = sp.getLong("last_queue_pos", 0L)
        set(v) = sp.edit().putLong("last_queue_pos", v).apply()

    fun clearArtworkCacheMarker() { sp.edit().remove("art_cache_marker").apply() }
}
