package com.yehudit.prompter

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * שירות נגישות שמזהה לחיצות משלט Bluetooth (עוצמה למעלה/למטה, Enter).
 * הוא רק "מציץ" בלחיצה: תמיד מחזיר false, כך שהלחיצה ממשיכה כרגיל
 * לאפליקציית המצלמה (שמתחילה/עוצרת הקלטה).
 */
class RemoteKeyService : AccessibilityService() {

    private var lastHandledAt = 0L

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode !in REMOTE_KEYS) return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        if (!PrompterBus.isOverlayShowing) return false

        // חלק מהשלטים שולחים שני מקשים בלחיצה אחת (למשל עוצמה + Enter).
        // מתעלמים מלחיצה נוספת בתוך זמן קצר כדי שלא תבטל את הראשונה.
        val now = SystemClock.uptimeMillis()
        if (now - lastHandledAt < DEBOUNCE_MS) return false
        lastHandledAt = now

        PrompterBus.send(PrompterCommand.REMOTE_PRESS)
        return false // לא חוסמים: המצלמה מקבלת את הלחיצה
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    companion object {
        private const val DEBOUNCE_MS = 600L
        private val REMOTE_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
        )

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, RemoteKeyService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
