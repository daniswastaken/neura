package com.neura.aura

import android.content.Context
import android.content.SharedPreferences

enum class MotionMode(val label: String, val fpsLabel: String, val frameIntervalMs: Long) {
    ADAPTIVE("Adaptive", "30 fps", 33L),   // Smooth active horizon plumes
    ECO("Eco", "12 fps", 83L),              // Low-power gentle motion
    STATIC("Static", "0 fps", 0L);          // Redraws only on state/progress change

    companion object {
        fun fromName(name: String?): MotionMode =
            entries.firstOrNull { it.name == name } ?: ADAPTIVE
    }
}

class NeuraPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var targetMinutes: Int
        get() = prefs.getInt(KEY_TARGET_MINUTES, DEFAULT_TARGET_MINUTES).coerceIn(15, 240)
        set(value) = prefs.edit().putInt(KEY_TARGET_MINUTES, value.coerceIn(15, 240)).apply()

    var intensity: Float
        get() = prefs.getFloat(KEY_INTENSITY, DEFAULT_INTENSITY).coerceIn(0.20f, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_INTENSITY, value.coerceIn(0.20f, 1.0f)).apply()

    var thicknessScale: Float
        get() = prefs.getFloat(KEY_THICKNESS_SCALE, DEFAULT_THICKNESS_SCALE).coerceIn(0.6f, 1.5f)
        set(value) = prefs.edit().putFloat(KEY_THICKNESS_SCALE, value.coerceIn(0.6f, 1.5f)).apply()

    var motionMode: MotionMode
        get() = MotionMode.fromName(prefs.getString(KEY_MOTION_MODE, MotionMode.ADAPTIVE.name))
        set(value) = prefs.edit().putString(KEY_MOTION_MODE, value.name).apply()

    var startOnBoot: Boolean
        get() = prefs.getBoolean(KEY_START_ON_BOOT, true)
        set(value) = prefs.edit().putBoolean(KEY_START_ON_BOOT, value).apply()

    var trackedDayKey: String
        get() = prefs.getString(KEY_TRACKED_DAY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TRACKED_DAY, value).apply()

    var trackedTodayMs: Long
        get() = prefs.getLong(KEY_TRACKED_TODAY_MS, 0L).coerceAtLeast(0L)
        set(value) = prefs.edit().putLong(KEY_TRACKED_TODAY_MS, value.coerceAtLeast(0L)).apply()

    var sessionStartElapsedMs: Long
        get() = prefs.getLong(KEY_SESSION_START_ELAPSED_MS, NO_SESSION)
        set(value) = prefs.edit().putLong(KEY_SESSION_START_ELAPSED_MS, value).apply()

    fun saveTrackingState(dayKey: String, todayMs: Long, sessionStartElapsedMs: Long) {
        prefs.edit()
            .putString(KEY_TRACKED_DAY, dayKey)
            .putLong(KEY_TRACKED_TODAY_MS, todayMs.coerceAtLeast(0L))
            .putLong(KEY_SESSION_START_ELAPSED_MS, sessionStartElapsedMs)
            .apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "neura_prefs"
        const val KEY_ENABLED = "enabled"
        const val KEY_TARGET_MINUTES = "target_minutes"
        const val KEY_INTENSITY = "intensity"
        const val KEY_THICKNESS_SCALE = "thickness_scale"
        const val KEY_MOTION_MODE = "motion_mode"
        const val KEY_START_ON_BOOT = "start_on_boot"
        const val KEY_TRACKED_DAY = "tracked_day"
        const val KEY_TRACKED_TODAY_MS = "tracked_today_ms"
        const val KEY_SESSION_START_ELAPSED_MS = "session_start_elapsed_ms"

        const val DEFAULT_TARGET_MINUTES = 60
        const val DEFAULT_INTENSITY = 0.68f
        const val DEFAULT_THICKNESS_SCALE = 1.0f
        const val NO_SESSION = -1L
    }
}
