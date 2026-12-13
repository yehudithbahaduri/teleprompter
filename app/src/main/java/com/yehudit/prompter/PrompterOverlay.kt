package com.yehudit.prompter

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.RippleDrawable
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Choreographer
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/**
 * החלון הצף. בנוי משני חלונות נפרדים:
 *  1. חלון הטקסט: לא מגיב למגע (FLAG_NOT_TOUCHABLE), כך שנגיעות עוברות לאפליקציית המצלמה שמתחתיו.
 *  2. סרגל הכפתורים: מגיב למגע, צמוד מתחת לחלון הטקסט.
 *
 * כל השליטה עוברת דרך [execute] כדי שאפשר יהיה לחבר בהמשך שלט Bluetooth דרך [PrompterBus].
 */
class PrompterOverlay(
    base: Context,
    private val prefs: Prefs,
    private val onCloseRequested: () -> Unit,
) : PrompterController {

    private enum class State { PAUSED, COUNTDOWN, PLAYING }

    private val ctx = ContextThemeWrapper(base, R.style.AppTheme)
    private val wm = ctx.getSystemService(WindowManager::class.java)!!
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()

    private val barHeight = dp(52f)
    private val minTextHeight = dp(90f)

    private val textView = PrompterTextView(ctx)
    private val countdownView = TextView(ctx).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 96f)
        setShadowLayer(dp(4f).toFloat(), 0f, 0f, Color.BLACK)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        visibility = View.GONE
    }
    private val textRoot = FrameLayout(ctx).apply {
        addView(textView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(countdownView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        // כפתורי נגינה לא מתהפכים בעברית (כמו בכל נגן מדיה)
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.bar_bg)
        setPadding(dp(4f), 0, dp(4f), 0)
    }
    private val playBtn: ImageButton
    private val speedLabel: TextView

    private val textParams = WindowManager.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        minTextHeight,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        // מאנדרואיד 12: נגיעות עוברות דרך חלון של אפליקציה אחרת רק אם השקיפות שלו
        // לא עולה על הסף של המערכת (בדרך כלל 0.8). אחרת המצלמה לא תקבל את הלחיצות.
        alpha = passThroughAlpha()
        title = "PrompterText"
    }

    private val barParams = WindowManager.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        barHeight,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "PrompterControls"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
    private var state = State.PAUSED
    private var lastFrameNanos = 0L
    private var countdownLeft = 0
    private var attached = false

    override val isPlaying: Boolean get() = state != State.PAUSED

    init {
        bar.addView(handleButton(R.drawable.ic_move, R.string.cd_move) { dy, startY, startH -> place(startY + dy, startH) })
        bar.addView(commandButton(R.drawable.ic_restart, R.string.cd_restart, PrompterCommand.RESTART))
        bar.addView(commandButton(R.drawable.ic_minus, R.string.cd_slower, PrompterCommand.SLOWER))
        speedLabel = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            minWidth = dp(28f)
        }
        bar.addView(speedLabel)
        bar.addView(commandButton(R.drawable.ic_plus, R.string.cd_faster, PrompterCommand.FASTER))
        playBtn = commandButton(R.drawable.ic_play, R.string.cd_play, PrompterCommand.TOGGLE)
        bar.addView(playBtn)
        bar.addView(handleButton(R.drawable.ic_resize, R.string.cd_resize) { dy, startY, startH -> place(startY, startH + dy) })
        bar.addView(commandButton(R.drawable.ic_close, R.string.cd_close, PrompterCommand.CLOSE))
    }

    // ---------- חלונות ----------

    fun show(text: String) {
        stop()
        textView.text = text
        applyPrefs()
        if (!attached) {
            val h = prefs.windowHeightPx.takeIf { it > 0 } ?: (screenHeight() * 0.3f).toInt()
            place(prefs.windowY, h)
            wm.addView(textRoot, textParams)
            wm.addView(bar, barParams)
            attached = true
        }
        updatePlayIcon()
    }

    fun destroy() {
        stop()
        if (attached) {
            runCatching { wm.removeView(bar) }
            runCatching { wm.removeView(textRoot) }
            attached = false
        }
    }

    /** מחיל גודל גופן, שקיפות ומהירות מההגדרות השמורות. */
    fun applyPrefs() {
        textView.setTextSizeSp(prefs.fontSizeSp)
        val a = (prefs.bgOpacityPercent * 255 / 100).coerceIn(0, 255)
        textRoot.setBackgroundColor(Color.argb(a, 0, 0, 0))
        speedLabel.text = prefs.speedLevel.toString()
    }

    private fun place(y: Int, h: Int) {
        val screenH = screenHeight()
        val height = h.coerceIn(minTextHeight, max(minTextHeight, screenH - barHeight))
        val top = y.coerceIn(0, max(0, screenH - height - barHeight))
        textParams.y = top
        textParams.height = height
        barParams.y = top + height
        // לא להסתיר את השורה הראשונה מאחורי חור המצלמה הקדמית
        textView.padTop = max(dp(8f), cutoutTop() - top + dp(4f))
        if (attached) {
            wm.updateViewLayout(textRoot, textParams)
            wm.updateViewLayout(bar, barParams)
        }
    }

    private fun screenHeight(): Int = wm.currentWindowMetrics.bounds.height()

    private fun cutoutTop(): Int =
        wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.displayCutout()).top

    private fun passThroughAlpha(): Float {
        val max = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService(InputManager::class.java)!!.maximumObscuringOpacityForTouch
        } else 0.8f
        return (max - 0.01f).coerceIn(0.1f, 1f)
    }

    // ---------- פקודות ----------

    override fun execute(command: PrompterCommand) {
        when (command) {
            PrompterCommand.PLAY -> play()
            PrompterCommand.PAUSE -> stop()
            PrompterCommand.TOGGLE -> if (state == State.PAUSED) play() else stop()
            PrompterCommand.FASTER -> changeSpeed(+1)
            PrompterCommand.SLOWER -> changeSpeed(-1)
            PrompterCommand.RESTART -> { stop(); textView.offset = 0f }
            PrompterCommand.CLOSE -> onCloseRequested()
            PrompterCommand.NUDGE_BACK -> textView.offset -= textView.height / 3f
            PrompterCommand.NUDGE_FORWARD -> textView.offset += textView.height / 3f
            PrompterCommand.REMOTE_PRESS -> if (state == State.PAUSED) play() else {
                stop()
                if (prefs.remoteResetOnStop) textView.offset = 0f
            }
        }
    }

    private fun changeSpeed(delta: Int) {
        prefs.speedLevel = prefs.speedLevel + delta
        speedLabel.text = prefs.speedLevel.toString()
    }

    private fun play() {
        if (state != State.PAUSED) return
        if (textView.atEnd) textView.offset = 0f
        // ספירה לאחור רק בתחילת התסריט. המשך אחרי השהיה מתחיל מיד,
        // כדי שעצירה והמשך של ההקלטה (למשל בשלט Bluetooth) לא ייצרו 3 שניות של שקט.
        if (textView.offset > 0f) {
            startScrolling()
            return
        }
        state = State.COUNTDOWN
        countdownLeft = 3
        countdownView.text = countdownLeft.toString()
        countdownView.visibility = View.VISIBLE
        handler.postDelayed(countdownTick, 1000)
        updatePlayIcon()
    }

    private val countdownTick = object : Runnable {
        override fun run() {
            if (state != State.COUNTDOWN) return
            countdownLeft--
            if (countdownLeft > 0) {
                countdownView.text = countdownLeft.toString()
                handler.postDelayed(this, 1000)
            } else {
                countdownView.visibility = View.GONE
                startScrolling()
            }
        }
    }

    private fun startScrolling() {
        state = State.PLAYING
        lastFrameNanos = 0L
        choreographer.postFrameCallback(frameCallback)
        updatePlayIcon()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (state != State.PLAYING) return
            if (lastFrameNanos != 0L) {
                val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                textView.offset += prefs.speedLevel * Prefs.DP_PER_SPEED_LEVEL * density * dt
            }
            lastFrameNanos = frameTimeNanos
            if (textView.atEnd) {
                stop()
                return
            }
            choreographer.postFrameCallback(this)
        }
    }

    private fun stop() {
        handler.removeCallbacks(countdownTick)
        choreographer.removeFrameCallback(frameCallback)
        countdownView.visibility = View.GONE
        state = State.PAUSED
        updatePlayIcon()
    }

    private fun updatePlayIcon() {
        if (state == State.PAUSED) {
            playBtn.setImageResource(R.drawable.ic_play)
            playBtn.contentDescription = ctx.getString(R.string.cd_play)
        } else {
            playBtn.setImageResource(R.drawable.ic_pause)
            playBtn.contentDescription = ctx.getString(R.string.cd_pause)
        }
    }

    // ---------- כפתורים ----------

    private fun baseButton(icon: Int, desc: Int): ImageButton = ImageButton(ctx).apply {
        setImageResource(icon)
        contentDescription = ctx.getString(desc)
        background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), null, null)
        scaleType = android.widget.ImageView.ScaleType.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(44f), barHeight)
    }

    private fun commandButton(icon: Int, desc: Int, command: PrompterCommand) =
        baseButton(icon, desc).apply { setOnClickListener { execute(command) } }

    /** כפתור גרירה: מחשב תזוזה אנכית מנקודת הנגיעה ומעדכן מיקום/גובה. */
    @SuppressLint("ClickableViewAccessibility")
    private fun handleButton(icon: Int, desc: Int, onDrag: (dy: Int, startY: Int, startH: Int) -> Unit) =
        baseButton(icon, desc).apply {
            var downRaw = 0f
            var startY = 0
            var startH = 0
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRaw = e.rawY; startY = textParams.y; startH = textParams.height
                        v.isPressed = true
                    }
                    MotionEvent.ACTION_MOVE -> onDrag((e.rawY - downRaw).toInt(), startY, startH)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        prefs.windowY = textParams.y
                        prefs.windowHeightPx = textParams.height
                    }
                }
                true
            }
        }
}
