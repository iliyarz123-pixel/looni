package com.looni.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var log: TextView
    private lateinit var scroll: ScrollView
    private lateinit var micBtn: Button
    private lateinit var recognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var router: CommandRouter
    private var ttsReady = false

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("looni", Context.MODE_PRIVATE)
        router = CommandRouter(this, AiBrain(prefs))

        buildUi(prefs)

        permLauncher.launch(
            arrayOf(
                Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE,
                Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS
            )
        )

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val r = tts.setLanguage(Locale("fa", "IR"))
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsReady) ttsReady = tts.setLanguage(Locale.getDefault()) >= 0
            }
        }

        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                micBtn.text = "🎤  بگو لونی"
                val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                append("🗣 شما: $said")
                lifecycleScope.launch {
                    val reply = router.handle(said.removePrefix("لونی").trim().ifEmpty { said })
                    append("🤖 لونی: $reply")
                    speak(reply)
                }
            }
            override fun onError(error: Int) {
                micBtn.text = "🎤  بگو لونی"
                append("⚠️ نشنیدم، دوباره امتحان کن.")
            }
            override fun onReadyForSpeech(p: Bundle?) { micBtn.text = "🎧  دارم گوش می‌دم..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        append("🤖 لونی: سلام! دکمه را بزن و دستورت را بگو.")
    }

    private fun buildUi(prefs: android.content.SharedPreferences) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 80, 40, 40)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val title = TextView(this).apply {
            text = "لونی"; textSize = 32f; gravity = Gravity.CENTER
        }
        log = TextView(this).apply { textSize = 17f; setLineSpacing(8f, 1f) }
        scroll = ScrollView(this).apply {
            addView(log)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        micBtn = Button(this).apply {
            text = "🎤  بگو لونی"; textSize = 20f
            setOnClickListener { listen() }
        }
        val settings = Button(this).apply {
            text = "⚙️ تنظیمات (کلید API)"
            setOnClickListener { showSettings(prefs) }
        }
        root.addView(title); root.addView(scroll); root.addView(micBtn); root.addView(settings)
        setContentView(root)
    }

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
        }
        recognizer.startListening(i)
    }

    private fun speak(text: String) {
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "looni")
    }

    private fun append(line: String) {
        log.append(line + "\n\n")
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun showSettings(prefs: android.content.SharedPreferences) {
        val et = EditText(this).apply {
            hint = "Anthropic API key (sk-ant-...)"
            setText(prefs.getString("api_key", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("کلید API")
            .setView(et)
            .setPositiveButton("ذخیره") { _, _ ->
                prefs.edit().putString("api_key", et.text.toString().trim()).apply()
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    override fun onDestroy() {
        recognizer.destroy()
        tts.shutdown()
        super.onDestroy()
    }
}
