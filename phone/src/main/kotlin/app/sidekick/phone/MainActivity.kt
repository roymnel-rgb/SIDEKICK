package app.sidekick.phone

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.sidekick.android.ReminderReceiver
import app.sidekick.android.Repo
import app.sidekick.core.PhraseParser
import app.sidekick.core.Reminder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Phone screen in a K.I.T.T. look: dark, red scanner light, one card per reminder.
 * Tap a card to open its buttons (Done / Snooze / Set time / Delete). Refreshes itself every 10 seconds.
 */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var input: EditText
    private lateinit var warning: TextView
    private lateinit var status: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var expandedId: String? = null
    private var lastSync: String = ""

    private val ticker = object : Runnable {
        override fun run() { refresh(false); ui.postDelayed(this, 10_000) }
    }

    // ------------------------------------------------------------ build screen

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderReceiver.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(18), dp(20), dp(18), dp(10))
        }

        // header: title + refresh
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("SIDEKICK", 26f, RED, bold = true, spacing = 0.22f))
            addView(label("YOUR DAILY ASSISTANT", 10f, DIM, spacing = 0.3f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("\u21BB", false) { refresh(true) }.apply { textSize = 20f })
        }
        root.addView(header)

        root.addView(ScannerView(this), LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(12); bottomMargin = dp(14) })

        // red banner when an Android setting could silence reminders
        warning = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f
            background = rounded(Color.parseColor("#B00020"), 12)
            setPadding(dp(14), dp(12), dp(14), dp(12)); visibility = View.GONE
        }
        root.addView(warning, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // input row
        input = EditText(this).apply {
            hint = "What do you need to remember?"
            setHintTextColor(DIM); setTextColor(TEXT); textSize = 17f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = rounded(CARD, 14, RED_DIM, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnEditorActionListener { _, _, _ -> add(text.toString()); text.clear(); true }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("\uD83C\uDFA4", false) { speak() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            addView(button("ADD", true) { add(input.text.toString()); input.text.clear() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
        }
        root.addView(row)

        status = label(" ", 12f, DIM, spacing = 0.05f).apply { setPadding(dp(4), dp(10), 0, dp(6)) }
        root.addView(status)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, 0, 1f))

        // footer: laptop link
        root.addView(button("LINK LINUX LAPTOP (SYNCTHING FOLDER)", false) {
            if (Build.VERSION.SDK_INT >= 30 && !FolderBridge.canUse())
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            else refresh(true)
        }.apply { textSize = 11f }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        checkHealth()
        ReminderReceiver.handleTick(this)   // catch up on anything that came due while away
        ui.removeCallbacks(ticker)
        ui.post(ticker)
        render()
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        super.onPause()
    }

    // ------------------------------------------------------------ actions

    /** Pull changes from the laptop and redraw. [manual] shows a message so you can see it did something. */
    private fun refresh(manual: Boolean) {
        if (manual) { status.text = "Syncing\u2026" }
        Thread {
            FolderBridge.sync(this)
            lastSync = DateTimeFormatter.ofPattern("HH:mm:ss").format(ZonedDateTime.now())
            runOnUiThread { render() }
        }.start()
    }

    private fun add(phrase: String) {
        if (phrase.isBlank()) return
        Repo.mutate(this) { s, now -> s.addFromPhrase(phrase, now) }
        render()
    }

    private fun speak() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        startActivityForResult(i, 1)
    }

    @Deprecated("Fine for a first version")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { add(it) }
    }

    private fun askTime(r: Reminder) {
        val box = EditText(this).apply {
            hint = "e.g. tomorrow at 9, in 20 minutes, next week"
            setHintTextColor(DIM); setTextColor(TEXT)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("When?")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Set") { _, _ ->
                val t = PhraseParser.parse("x " + box.text.toString(), ZonedDateTime.now())
                val due = t.due
                if (due == null) Toast.makeText(this, "Couldn't find a time in that.", Toast.LENGTH_SHORT).show()
                else { Repo.mutate(this) { s, n -> s.setDue(r.id, due, n) }; render() }
            }.show()
    }

    /** Finds Android settings that would make reminders fail silently, and offers a one-tap fix for the first. */
    private fun checkHealth() {
        var message: String? = null
        var fix: Intent? = null
        val uri = Uri.parse("package:$packageName")
        if (!getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
            message = "Notifications are OFF - reminders cannot alert you. Tap to turn them on."
            fix = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else if (Build.VERSION.SDK_INT >= 31 &&
            !getSystemService(android.app.AlarmManager::class.java).canScheduleExactAlarms()) {
            message = "Exact alarms are OFF - reminders may be late. Tap to allow."
            fix = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri)
        } else if (!getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            message = "Battery saver may stop reminders. Tap and choose Allow."
            fix = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri)
        }
        if (message == null) { warning.visibility = View.GONE; return }
        warning.text = "\u26A0 $message"
        warning.visibility = View.VISIBLE
        warning.setOnClickListener { runCatching { startActivity(fix) } }
    }

    // ------------------------------------------------------------ list

    private fun render() {
        list.removeAllViews()
        val fmt = DateTimeFormatter.ofPattern("EEE d MMM  HH:mm")
        val now = ZonedDateTime.now()
        val items = Repo.active(this)
        status.text = (if (lastSync.isEmpty()) "" else "Synced $lastSync  \u00B7  ") + "${items.size} reminder${if (items.size == 1) "" else "s"}" +
                (if (!FolderBridge.canUse()) "  \u00B7  laptop not linked" else "")

        if (items.isEmpty()) {
            list.addView(label("ALL CLEAR", 22f, RED_DIM, bold = true, spacing = 0.25f).apply { gravity = Gravity.CENTER; setPadding(0, dp(48), 0, dp(6)) })
            list.addView(label("Nothing to remember. Type or speak something above.", 14f, DIM).apply { gravity = Gravity.CENTER })
            return
        }
        // Drawing thousands of rows would crawl; show the soonest ones. Everything still alerts when due.
        if (items.size > MAX_ROWS) list.addView(label("Showing the next $MAX_ROWS of ${items.size}. Every reminder still alerts you when it is due.", 13f, DIM).apply { setPadding(dp(4), 0, 0, dp(8)) })
        for (r in items.take(MAX_ROWS)) list.addView(card(r, fmt, now))
    }

    private fun card(r: Reminder, fmt: DateTimeFormatter, now: ZonedDateTime): View {
        val f = r.fireAt()
        val inbox = f == null
        val overdue = f != null && !f.isAfter(now)
        val accent = if (inbox) AMBER else if (overdue) RED else RED_DIM
        val open = expandedId == r.id

        val title = label(r.text, 17f, TEXT, bold = true)
        val whenText = when {
            inbox -> "NEEDS A TIME"
            overdue -> "OVERDUE  \u00B7  " + f!!.format(fmt).uppercase()
            else -> f!!.format(fmt).uppercase()
        }
        val sub = label(whenText, 13f, if (inbox) AMBER else if (overdue) RED else DIM, bold = true).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val tags = listOfNotNull(
            if (r.recurrence.isRepeating()) "\u21BB REPEATS" else null,
            if (r.timeAssumed && !inbox) "TIME ASSUMED" else null).joinToString("   ")

        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            addView(title)
            addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(3) })
            if (tags.isNotEmpty()) addView(label(tags, 10f, DIM, spacing = 0.12f), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
            if (open) addView(actions(r, inbox), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        val stripe = View(this).apply { background = rounded(accent, 4) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(if (open) CARD_SEL else CARD, 14, if (open) RED else mix(CARD, accent, 0.35f), 1)
            addView(stripe, LinearLayout.LayoutParams(dp(5), -1).apply { setMargins(dp(6), dp(8), 0, dp(8)) })
            addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            isClickable = true
            setOnClickListener { expandedId = if (open) null else r.id; render() }
        }
        return FrameCard(this, body)
    }

    private fun actions(r: Reminder, inbox: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val lp = { LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) } }
        if (!inbox) addView(button("\u2713 DONE", true) { Repo.mutate(context) { s, n -> s.complete(r.id, n) }; expandedId = null; render() }, lp())
        if (!inbox) addView(button("+10 MIN", false) { Repo.mutate(context) { s, n -> s.snooze(r.id, 10, n) }; expandedId = null; render() }, lp())
        addView(button("TIME", inbox) { askTime(r) }, lp())
        addView(button("DELETE", false) { Repo.mutate(context) { s, n -> s.delete(r.id, n) }; expandedId = null; render() }, lp())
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

    /** Flat rounded button, red when primary, outlined otherwise, with a ripple on touch. */
    private fun button(t: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 13f; gravity = Gravity.CENTER; letterSpacing = 0.1f
        setTextColor(TEXT); setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(16), dp(11), dp(16), dp(11))
        val base = if (primary) rounded(RED, 12) else rounded(CARD, 12, RED_DIM, 1)
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), base, null)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Adds the gap between cards. */
    private class FrameCard(ctx: Context, child: View) : LinearLayout(ctx) {
        init {
            orientation = LinearLayout.VERTICAL
            addView(child, ViewGroup.LayoutParams(-1, -2))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * ctx.resources.displayMetrics.density).toInt() }
        }
    }

    /** The red sweeping light from Knight Rider. */
    private class ScannerView(ctx: Context) : View(ctx) {
        private var pos = 0f
        private var last = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1700
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

        override fun onDraw(c: Canvas) {
            val dir = if (pos >= last) 1 else -1
            last = pos
            val n = 24
            val gap = 4f * resources.displayMetrics.density
            val w = (width - gap * (n - 1)) / n
            val h = height.toFloat()
            for (i in 0 until n) {
                val centre = (i + 0.5f) / n
                val d = centre - pos
                val behind = d * dir < 0
                val a = maxOf(0f, 1f - Math.abs(d) * (if (behind) 5f else 11f))
                val x = i * (w + gap)
                if (a > 0.45f) {
                    paint.color = Color.argb((70 * a).toInt(), 255, 42, 42)
                    c.drawRoundRect(RectF(x - gap * 0.7f, 0f, x + w + gap * 0.7f, h), 6f, 6f, paint)
                }
                paint.color = mix(RED_DARK, RED, a)
                c.drawRoundRect(RectF(x, h * 0.15f, x + w, h * 0.85f), 4f, 4f, paint)
            }
        }
    }

    companion object {
        private const val MAX_ROWS = 300
        private val BG = Color.parseColor("#0B0B0E")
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
