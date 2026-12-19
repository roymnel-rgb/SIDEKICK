package app.sidekick.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.sidekick.android.Repo
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** The watch's list. Tap a reminder to mark it done. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 40, 28, 40) }
        setContentView(ScrollView(this).apply { addView(list) })
    }

    override fun onResume() { super.onResume(); render() }

    private fun render() {
        list.removeAllViews()
        list.addView(Button(this).apply {
            text = "\uD83C\uDFA4 Remember"
            setOnClickListener { startActivity(Intent(context, VoiceCaptureActivity::class.java)) }
        })
        val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
        val now = ZonedDateTime.now()
        val items = Repo.active(this)
        if (items.isEmpty()) list.addView(TextView(this).apply { text = "Nothing to remember."; gravity = Gravity.CENTER })
        for (r in items) {
            val f = r.fireAt()
            val overdue = f != null && !f.isAfter(now)
            list.addView(TextView(this).apply {
                text = (if (overdue) "\u2757 " else "") + r.text + "\n" + (f?.format(fmt) ?: "needs a time")
                textSize = 16f; setPadding(0, 14, 0, 14)
                setOnClickListener { Repo.mutate(context) { s, n -> s.complete(r.id, n) }; render() }
            })
        }
    }
}
