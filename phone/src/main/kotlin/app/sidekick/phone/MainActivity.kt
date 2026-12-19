package app.sidekick.phone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.sidekick.android.ReminderReceiver
import app.sidekick.android.Repo
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Phone screen: type or speak a reminder, tap one to mark it done, long-press to delete. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var input: EditText
    private lateinit var warning: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderReceiver.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32) }
        input = EditText(this).apply { hint = "e.g. take my pills after dinner"; maxLines = 3 }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply { text = "\uD83C\uDFA4"; setOnClickListener { speak() } })
        row.addView(Button(this).apply { text = "Add"; setOnClickListener { add(input.text.toString()); input.setText("") } })
        root.addView(row)
        // Red banner shown whenever an Android setting could stop reminders from alerting.
        warning = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xFFB00020.toInt()); textSize = 16f
            setPadding(24, 20, 24, 20); visibility = android.view.View.GONE
        }
        root.addView(warning)
        root.addView(Button(this).apply {
            text = "Link Linux laptop (Syncthing folder)"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 30 && !FolderBridge.canUse())
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                else { FolderBridge.sync(this@MainActivity); Toast.makeText(context, "Synced with ${FolderBridge.dir()}", Toast.LENGTH_SHORT).show() }
            }
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        checkHealth()
        app.sidekick.android.ReminderReceiver.handleTick(this)   // catch up on anything that came due while away
        Thread { FolderBridge.sync(this); runOnUiThread { render() } }.start()
        render()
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
        if (message == null) { warning.visibility = android.view.View.GONE; return }
        warning.text = "\u26A0 $message"
        warning.visibility = android.view.View.VISIBLE
        warning.setOnClickListener { runCatching { startActivity(fix) } }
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

    private fun render() {
        list.removeAllViews()
        val fmt = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a")
        val now = ZonedDateTime.now()
        val items = Repo.active(this)
        if (items.isEmpty()) list.addView(TextView(this).apply { text = "Nothing to remember."; gravity = Gravity.CENTER; setPadding(0, 48, 0, 0) })
        // Drawing thousands of rows would crawl; show the soonest ones. Everything still alerts when due.
        val shown = items.take(MAX_ROWS)
        if (items.size > MAX_ROWS) list.addView(TextView(this).apply {
            text = "Showing the next $MAX_ROWS of ${items.size} reminders. Every one will still alert you when it is due."
            textSize = 14f; setPadding(0, 12, 0, 12)
        })
        for (r in shown) {
            val f = r.fireAt()
            val overdue = f != null && !f.isAfter(now)
            list.addView(TextView(this).apply {
                text = (if (overdue) "\u2757 " else "") + r.text + "\n" +
                        (f?.format(fmt)?.plus(if (r.timeAssumed) "  (time assumed)" else "") ?: "needs a time") +
                        (if (r.recurrence.isRepeating()) "  \u21BB ${r.recurrence}" else "")
                textSize = 17f; setPadding(0, 20, 0, 20)
                setOnClickListener { Repo.mutate(context) { s, n -> s.complete(r.id, n) }; render() }
                setOnLongClickListener { Repo.mutate(context) { s, n -> s.delete(r.id, n) }; render(); true }
            })
        }
    }

    companion object { private const val MAX_ROWS = 300 }
}
