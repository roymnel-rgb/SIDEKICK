package app.sidekick.wear

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognizerIntent
import android.view.Gravity
import android.widget.TextView
import app.sidekick.android.AlarmScheduler
import app.sidekick.android.ReminderReceiver
import app.sidekick.android.Repo
import app.sidekick.core.Reminder
import java.time.format.DateTimeFormatter

/**
 * "Hey KITT" moment: open (button shortcut) -> listening immediately -> speak -> buzz -> done.
 * The words are saved FIRST, parsed second, so a thought is never lost.
 */
class VoiceCaptureActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderReceiver.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        AlarmScheduler.rescheduleAll(this)    // belt and braces: make sure alarms are armed whenever the app opens
        listen()
    }

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)      // private and works without a connection if the language pack is installed
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "What should I remember?")
        try { startActivityForResult(i, REQ) } catch (e: ActivityNotFoundException) {
            show("No speech recognizer found on this watch.", Color.RED); buzz(ERROR); close(3500)
        }
    }

    @Deprecated("Fine for a first version; migrate to the Activity Result API later")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (requestCode != REQ || resultCode != RESULT_OK || said.isNullOrBlank()) {
            show("Didn't catch that.\nPress the button to try again.", Color.YELLOW); buzz(ERROR); close(2500); return
        }
        var saved: Reminder? = null
        Repo.mutate(this) { store, now -> saved = store.addFromPhrase(said, now) }
        val r = saved!!
        val fmt = DateTimeFormatter.ofPattern("EEE h:mm a")
        if (r.due == null) {
            show("Saved:\n${r.text}\n\nNeeds a time", Color.YELLOW); buzz(NEEDS_TIME)
        } else {
            show("Got it \u2713\n${r.text}\n${r.due.format(fmt)}${if (r.timeAssumed) "\n(time assumed)" else ""}", Color.GREEN)
            buzz(OK)
        }
        close(3000)
    }

    private fun show(msg: String, color: Int) {
        setContentView(TextView(this).apply {
            text = msg; textSize = 18f; gravity = Gravity.CENTER; setTextColor(color); setPadding(24, 24, 24, 24)
        })
    }

    private fun buzz(pattern: LongArray) {
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private fun close(ms: Long) { handler.postDelayed({ finish() }, ms) }

    companion object {
        private const val REQ = 1
        private val OK = longArrayOf(0, 120, 80, 120)                    // two quick taps = saved with a time
        private val NEEDS_TIME = longArrayOf(0, 100, 80, 100, 80, 100)   // three taps = saved, needs a time
        private val ERROR = longArrayOf(0, 500)                          // one long buzz = try again
    }
}
