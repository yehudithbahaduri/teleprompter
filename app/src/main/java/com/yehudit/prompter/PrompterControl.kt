package com.yehudit.prompter

import android.os.Handler
import android.os.Looper

/**
 * פקודות לחלון הצף. כל מקור שליטה (כפתורי החלון, ההתראה, ובעתיד שלט Bluetooth
 * דרך שירות נגישות) שולח את אותן פקודות דרך [PrompterBus].
 */
enum class PrompterCommand {
    PLAY, PAUSE, TOGGLE, FASTER, SLOWER, RESTART, CLOSE,
    /** קפיצה קצרה אחורה/קדימה בטקסט (שימושי לשלט). */
    NUDGE_BACK, NUDGE_FORWARD,
    /** לחיצה על השלט: אם עצור – הפעלה; אם רץ – השהיה (או חזרה להתחלה, לפי ההגדרה). */
    REMOTE_PRESS,
}

interface PrompterController {
    val isPlaying: Boolean
    fun execute(command: PrompterCommand)
}

/**
 * נקודת חיבור אחת לחלון הצף מכל מקום באותו תהליך.
 * דוגמה לשלב הבא (שירות נגישות שמקבל לחיצות שלט):
 *
 *   override fun onKeyEvent(e: KeyEvent): Boolean {
 *       if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
 *           return PrompterBus.send(PrompterCommand.TOGGLE)
 *       return false
 *   }
 */
object PrompterBus {
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var active: PrompterController? = null
        internal set

    val isOverlayShowing: Boolean get() = active != null

    /** מחזיר true אם יש חלון פתוח שקיבל את הפקודה. בטוח לקריאה מכל thread. */
    fun send(command: PrompterCommand): Boolean {
        val c = active ?: return false
        if (Looper.myLooper() == Looper.getMainLooper()) c.execute(command) else main.post { c.execute(command) }
        return true
    }
}
