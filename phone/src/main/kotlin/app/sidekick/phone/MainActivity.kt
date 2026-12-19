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
        Thread { FolderBridge.sync(this); runOnUiThread { render() } }.start()
        render()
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
        for (r in items) {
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
}
