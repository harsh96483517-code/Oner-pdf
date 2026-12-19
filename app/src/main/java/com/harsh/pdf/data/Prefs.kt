package com.harsh.pdf.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.reflect.KProperty

/** Boolean setting that is both Compose state (UI updates instantly) and persisted. */
class BoolPref(private val sp: SharedPreferences, private val key: String, val default: Boolean) {
    private var state by mutableStateOf(sp.getBoolean(key, default))
    operator fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = state
    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
        state = value; sp.edit().putBoolean(key, value).apply()
    }
}

class IntPref(private val sp: SharedPreferences, private val key: String, val default: Int) {
    private var state by mutableStateOf(sp.getInt(key, default))
    operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = state
    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
        state = value; sp.edit().putInt(key, value).apply()
    }
}

/** All user-editable settings. Every property is observable by Compose. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("harsh_prefs", Context.MODE_PRIVATE)

    // ---- library look (sort / layout / theme are mirrored by LibraryVm)
    var sortMode: SortMode
        get() = enumOf(sp.getString("sort", null), SortMode.DateNew)
        set(v) { sp.edit().putString("sort", v.name).apply() }
    var viewMode: ViewMode
        get() = enumOf(sp.getString("view", null), ViewMode.Auto)
        set(v) { sp.edit().putString("view", v.name).apply() }
    var themeMode: ThemeMode
        get() = enumOf(sp.getString("theme", null), ThemeMode.System)
        set(v) { sp.edit().putString("theme", v.name).apply() }

    private val _showPages = BoolPref(sp, "showPages", true)
    private val _showSize = BoolPref(sp, "showSize", true)
    private val _showOpened = BoolPref(sp, "showOpened", true)
    private val _smoothMotion = BoolPref(sp, "motion", true)
    private val _thumbQuality = IntPref(sp, "thumbQ", 1)
    var showPages by _showPages
    var showSize by _showSize
    var showOpened by _showOpened
    /** Spring/placement animations. Turn off for the lightest possible scrolling. */
    var smoothMotion by _smoothMotion
    /** 0 = light (fast), 1 = normal, 2 = sharp. */
    var thumbQuality by _thumbQuality
    val thumbWidth: Int get() = when (thumbQuality) { 0 -> 320; 2 -> 640; else -> 460 }

    // ---- reader
    private val _restorePosition = BoolPref(sp, "restorePos", true)
    private val _keepScreenOn = BoolPref(sp, "keepOn", true)
    private val _nightMode = BoolPref(sp, "night", false)
    private val _viewerBg = IntPref(sp, "viewerBg", 0)
    private val _pageGap = IntPref(sp, "gap", 0)
    private val _doubleTapZoom = IntPref(sp, "dtz", 1)
    var restorePosition by _restorePosition
    var keepScreenOn by _keepScreenOn
    /** Inverts page colours for comfortable night reading. */
    var nightMode by _nightMode
    /** 0 auto, 1 light, 2 dark, 3 black, 4 sepia. */
    var viewerBg by _viewerBg
    /** 0 small, 1 medium, 2 large. */
    var pageGap by _pageGap
    /** 0 = 2x, 1 = 2.5x, 2 = 3x. */
    var doubleTapZoom by _doubleTapZoom
    val doubleTapScale: Float get() = when (doubleTapZoom) { 0 -> 2f; 2 -> 3f; else -> 2.5f }
    val pageGapDp: Int get() = when (pageGap) { 0 -> 4; 2 -> 18; else -> 10 }

    // ---- updates
    private val _autoUpdate = BoolPref(sp, "autoUpdate", true)
    /** Look for a new version on GitHub each time the app starts. */
    var autoUpdateCheck by _autoUpdate

    // ---- editing & output
    private val _penColor = IntPref(sp, "penColor", 0xFFE53935.toInt())
    private val _penWidthPct = IntPref(sp, "penW", 4)
    private val _saveNext = BoolPref(sp, "saveNext", true)
    private val _jpgQuality = IntPref(sp, "jpgQ", 1)
    var penColor by _penColor
    /** Pen thickness in 1/1000 of the page width. */
    var penWidthPct by _penWidthPct
    /** true: edited/converted copies are saved next to the original; false: in Documents/HARSH PDF. */
    var saveNextToOriginal by _saveNext
    /** 0 = 1600 px, 1 = 2400 px, 2 = 3000 px wide JPG pages. */
    var jpgQuality by _jpgQuality
    val jpgWidthPx: Int get() = when (jpgQuality) { 0 -> 1600; 2 -> 3000; else -> 2400 }

    fun resetAll() {
        sp.edit().clear().apply()
        showPages = true; showSize = true; showOpened = true; smoothMotion = true; thumbQuality = 1
        restorePosition = true; keepScreenOn = true; nightMode = false; viewerBg = 0; pageGap = 0; doubleTapZoom = 1
        penColor = 0xFFE53935.toInt(); penWidthPct = 4; saveNextToOriginal = true; jpgQuality = 1; autoUpdateCheck = true
    }

    private inline fun <reified E : Enum<E>> enumOf(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
