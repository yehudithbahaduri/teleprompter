package com.yehudit.prompter

import android.content.Context
import android.content.SharedPreferences

/** הגדרות שנשמרות בין הפעלות. */
class Prefs(context: Context) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var fontSizeSp: Int
        get() = sp.getInt(KEY_FONT, 38).coerceIn(FONT_MIN, FONT_MAX)
        set(v) = sp.edit().putInt(KEY_FONT, v.coerceIn(FONT_MIN, FONT_MAX)).apply()

    /** רמת מהירות 1..40. כל רמה = 5dp לשנייה. */
    var speedLevel: Int
        get() = sp.getInt(KEY_SPEED, 6).coerceIn(SPEED_MIN, SPEED_MAX)
        set(v) = sp.edit().putInt(KEY_SPEED, v.coerceIn(SPEED_MIN, SPEED_MAX)).apply()

    /** כהות הרקע באחוזים 0..100. */
    var bgOpacityPercent: Int
        get() = sp.getInt(KEY_OPACITY, 60).coerceIn(0, 100)
        set(v) = sp.edit().putInt(KEY_OPACITY, v.coerceIn(0, 100)).apply()

    /** גובה חלון הטקסט בפיקסלים (0 = ברירת מחדל). */
    var windowHeightPx: Int
        get() = sp.getInt(KEY_HEIGHT, 0)
        set(v) = sp.edit().putInt(KEY_HEIGHT, v).apply()

    /** מיקום אנכי של חלון הטקסט בפיקסלים מראש המסך. */
    var windowY: Int
        get() = sp.getInt(KEY_Y, 0)
        set(v) = sp.edit().putInt(KEY_Y, v).apply()

    /** לחיצה שנייה על השלט: false = השהיה (ממשיכים מאותו מקום), true = עצירה וחזרה להתחלה. */
    var remoteResetOnStop: Boolean
        get() = sp.getBoolean(KEY_REMOTE_RESET, false)
        set(v) = sp.edit().putBoolean(KEY_REMOTE_RESET, v).apply()

    var askedNotificationPermission: Boolean
        get() = sp.getBoolean(KEY_ASKED_NOTIF, false)
        set(v) = sp.edit().putBoolean(KEY_ASKED_NOTIF, v).apply()

    companion object {
        private const val NAME = "settings"
        const val KEY_FONT = "font_size_sp"
        const val KEY_SPEED = "speed_level"
        const val KEY_OPACITY = "bg_opacity"
        const val KEY_HEIGHT = "window_height"
        const val KEY_Y = "window_y"
        const val KEY_REMOTE_RESET = "remote_reset_on_stop"
        private const val KEY_ASKED_NOTIF = "asked_notif"

        const val FONT_MIN = 18
        const val FONT_MAX = 96
        const val SPEED_MIN = 1
        const val SPEED_MAX = 40
        const val DP_PER_SPEED_LEVEL = 5f
    }
}
