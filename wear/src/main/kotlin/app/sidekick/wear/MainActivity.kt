package app.sidekick.wear

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.sidekick.android.ReminderReceiver
import app.sidekick.android.Repo
import app.sidekick.core.Reminder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * The watch's list, in the same K.I.T.T. look as the phone. Tap a reminder to open its buttons
 * (Done / +10 / Delete) so a brush of the wrist never completes anything by accident.
 * It re-reads itself every few seconds, so changes arriving from the phone show up on their own.
 */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private var expandedId: String? = null
    private val ui = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() { render(); ui.postDelayed(this, 5_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            // generous side margins so nothing is clipped by a round screen
            setPadding(dp(26), dp(30), dp(26), dp(40))
            addView(label("SIDEKICK", 13f, RED, bold = true, spacing = 0.25f).apply { gravity = Gravity.CENTER })
            addView(ScannerView(this@MainActivity), LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(6); bottomMargin = dp(10) })
            addView(button("\uD83C\uDFA4  REMEMBER", true) { startActivity(Intent(this@MainActivity, VoiceCaptureActivity::class.java)) })
            addView(ScrollView(this@MainActivity).apply { addView(list); isVerticalScrollBarEnabled = false },
                LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        ReminderReceiver.handleTick(this)   // alert for anything that came due while the screen was off
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    override fun onPause() { ui.removeCallbacks(ticker); super.onPause() }

    private fun render() {
        list.removeAllViews()
        val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
        val now = ZonedDateTime.now()
        val items = Repo.active(this)
        if (items.isEmpty()) {
            list.addView(label("ALL CLEAR", 15f, RED_DIM, bold = true, spacing = 0.2f).apply { gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(4)) })
            list.addView(label("Nothing to remember.", 12f, DIM).apply { gravity = Gravity.CENTER })
            return
        }
        for (r in items.take(MAX_ROWS)) list.addView(card(r, fmt, now))
    }

    private fun card(r: Reminder, fmt: DateTimeFormatter, now: ZonedDateTime): View {
        val f = r.fireAt()
        val inbox = f == null
        val overdue = f != null && !f.isAfter(now)
        val accent = if (inbox) AMBER else if (overdue) RED else RED_DIM
        val open = expandedId == r.id
        val whenText = when {
            inbox -> "NEEDS A TIME"
            overdue -> "OVERDUE \u00B7 " + f!!.format(fmt).uppercase()
            else -> f!!.format(fmt).uppercase()
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
            addView(label(r.text, 14f, TEXT, bold = true))
            addView(label(whenText, 11f, if (inbox) AMBER else if (overdue) RED else DIM, bold = true).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            })
            if (open) addView(actions(r, inbox), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(if (open) CARD_SEL else CARD, 12, if (open) RED else CARD, 1)
            addView(View(context).apply { background = rounded(accent, 3) }, LinearLayout.LayoutParams(dp(4), -1).apply { setMargins(dp(4), dp(6), 0, dp(6)) })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            isClickable = true
            setOnClickListener { expandedId = if (open) null else r.id; render() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
        }
    }

    private fun actions(r: Reminder, inbox: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val lp = { LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) } }
        if (!inbox) addView(button("\u2713", true) { Repo.mutate(context) { s, n -> s.complete(r.id, n) }; expandedId = null; render() }.apply { textSize = 15f }, lp())
        if (!inbox) addView(button("+10", false) { Repo.mutate(context) { s, n -> s.snooze(r.id, 10, n) }; expandedId = null; render() }.apply { textSize = 12f }, lp())
        addView(button("\u2715", false) { Repo.mutate(context) { s, n -> s.delete(r.id, n) }; expandedId = null; render() }.apply { textSize = 14f }, lp())
    }

    // ------------------------------------------------------------ look

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radiusDp: Int, stroke: Int = 0, strokeDp: Int = 0) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radiusDp).toFloat()
        if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
    }

    private fun label(t: String, sp: Float, color: Int, bold: Boolean = false, spacing: Float = 0f) = TextView(this).apply {
        text = t; textSize = sp; setTextColor(color); letterSpacing = spacing
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(t: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 13f; gravity = Gravity.CENTER; letterSpacing = 0.08f
        setTextColor(TEXT); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(8), dp(9), dp(8), dp(9))
        val base = if (primary) rounded(RED, 16) else rounded(CARD, 16, RED_DIM, 1)
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), base, null)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** The red sweeping light from Knight Rider. */
    private class ScannerView(ctx: Context) : View(ctx) {
        private var pos = 0f
        private var last = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
        override fun onDraw(c: Canvas) {
            val dir = if (pos >= last) 1 else -1
            last = pos
            val n = 14
            val gap = 3f * resources.displayMetrics.density
            val w = (width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val d = (i + 0.5f) / n - pos
                val a = maxOf(0f, 1f - Math.abs(d) * (if (d * dir < 0) 5f else 11f))
                val x = i * (w + gap)
                paint.color = mix(RED_DARK, RED, a)
                c.drawRoundRect(RectF(x, 0f, x + w, height.toFloat()), 3f, 3f, paint)
            }
        }
    }

    companion object {
        private const val MAX_ROWS = 100
        private val CARD = Color.parseColor("#15151B")
        private val CARD_SEL = Color.parseColor("#241017")
        private val RED = Color.parseColor("#FF2A2A")
        private val RED_DIM = Color.parseColor("#6E1414")
        private val RED_DARK = Color.parseColor("#2A0D0D")
        private val AMBER = Color.parseColor("#FFB020")
        private val TEXT = Color.parseColor("#F1F1F4")
        private val DIM = Color.parseColor("#8C8C96")

        private fun mix(a: Int, b: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            return Color.rgb(
                (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
                (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
                (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt())
        }
    }
}
