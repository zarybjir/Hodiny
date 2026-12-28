package cz.stihnuto.panel.pages

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import cz.stihnuto.panel.App
import cz.stihnuto.panel.Ui
import cz.stihnuto.panel.claude.Assistant
import java.util.Locale

/** Hlasový asistent: klepni na mikrofon a řekni, co chceš. */
class ClaudePage(ctx: Context) : Page(ctx) {
    private val app = App.instance
    private val u = Ui.unit(ctx)
    private val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((u * 6).toInt(), (u * 5).toInt(), (u * 6).toInt(), (u * 8).toInt())
    }
    override val view: View = root

    private val mic = MicButton(ctx) { listen() }
    private val status = Ui.text(ctx, "", u * 4.2f, Ui.DIM).apply { gravity = Gravity.CENTER }
    private val you = Ui.text(ctx, "", u * 5f, Ui.DIM)
    private val answer = Ui.text(ctx, "", u * 6.5f, Ui.TEXT)
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        val left = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        left.addView(mic, LinearLayout.LayoutParams((u * 34).toInt(), (u * 34).toInt()))
        left.addView(status, LinearLayout.LayoutParams((u * 50).toInt(), -2).apply { topMargin = (u * 3).toInt() })
        root.addView(left, LinearLayout.LayoutParams(-2, -1).apply { gravity = Gravity.CENTER_VERTICAL })

        val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        right.addView(you)
        val scroll = ScrollView(ctx).apply { addView(answer) }
        right.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = (u * 2).toInt() })

        // rychlé dotazy — fungují i bez mikrofonu
        val chips = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        listOf(
            listOf("Jak bude zítra?", "Bude dnes pršet?"),
            listOf("Kde se topí?", "Pusť hudbu"),
            listOf("Vtip", "Co s dětmi?"),
        ).forEach { row ->
            val r = LinearLayout(ctx)
            row.forEachIndexed { i, q ->
                r.addView(Ui.button(ctx, q, u * 4f) {
                    when (q) { "Vtip" -> tellJoke(); "Co s dětmi?" -> kidsWeekend(); else -> ask(q) }
                },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = (u * 2).toInt() })
            }
            chips.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (u * 2).toInt() })
        }
        right.addView(chips)
        root.addView(right, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = (u * 6).toInt() })
        tts = TextToSpeech(ctx) { st ->
            ttsReady = st == TextToSpeech.SUCCESS &&
                tts?.setLanguage(Locale("cs", "CZ"))?.let { it >= TextToSpeech.LANG_AVAILABLE } == true
        }
        // tablet: povel po aktivačním slově rozpozná Google (mnohem přesnější než offline Vosk)
        cz.stihnuto.panel.VoiceWake.googleCommands = googleSpeech() && app.settings.voiceMode == "vosk"
        cz.stihnuto.panel.VoiceWake.onWake = {
            app.main.post {
                app.showPage("claude")
                you.text = ""
                answer.text = ""
                status.text = "Poslouchám…"
                mic.active = true
                if (cz.stihnuto.panel.VoiceWake.googleCommands) listen()
            }
        }
        cz.stihnuto.panel.VoiceWake.onCommand = { cmd -> app.main.post { app.showPage("claude"); ask(cmd) } }
        cz.stihnuto.panel.VoiceWake.onAnswer = { reply ->
            app.main.post {
                app.showPage("claude")
                you.text = ""
                answer.text = reply
                idle()
                speak(reply)
            }
        }
    }

    private fun idle() {
        val noKey = if (app.settings.aiProvider == "gemini") app.settings.geminiKey.isBlank() else app.settings.anthropicKey.isBlank()
        status.text = if (noKey) "Nejdřív vlož klíč (Claude nebo Gemini) v nastavení"
        else if (cz.stihnuto.panel.Transcribe.available(app) || SpeechRecognizer.isRecognitionAvailable(ctx) || cz.stihnuto.panel.VoiceWake.running) "Klepni a mluv, nebo řekni „${app.settings.wakePhrase}“"
        else "Zapni hlasovou aktivaci v okně Aplikace — pak půjde mluvit"
        mic.active = false
    }

    /** Tablet s rozpoznáváním řeči od Googlu (hodiny ho nemají). */
    private fun googleSpeech() = app.settings.tablet && SpeechRecognizer.isRecognitionAvailable(ctx)

    private fun listen() {
        // Hodiny: nejspolehlivější je nahrát větu a nechat ji přepsat Gemini (rozumí česky výborně).
        // Tablet má lepší mikrofon a rozpoznávání od Googlu — to je rychlejší a stačí.
        if (cz.stihnuto.panel.Transcribe.available(app) && !googleSpeech()) {
            tts?.stop()
            cz.stihnuto.panel.VoiceWake.pause(true)
            mic.active = true
            status.text = "Poslouchám…"
            you.text = ""
            val gemini = app.settings.aiProvider == "gemini"
            cz.stihnuto.panel.VoiceWake.recordUtterance(app) { pcm ->
                app.main.post { mic.active = false; status.text = if (pcm == null) "Nic jsem neslyšel" else "Přemýšlím…" }
                if (pcm == null) { cz.stihnuto.panel.VoiceWake.pause(false); return@recordUtterance }
                if (gemini) {
                    // Gemini odpovídá rovnou z nahrávky — jedno volání
                    assistant(app).askAudio(pcm, "direct") { reply ->
                        cz.stihnuto.panel.VoiceWake.log("odpověď: ${reply.take(60)}")
                        cz.stihnuto.panel.VoiceWake.pause(false)
                        app.main.post {
                            if (reply.isNotBlank()) { you.text = ""; answer.text = reply; idle(); speak(reply) }
                            else if (status.text == "Přemýšlím…") status.text = "Nerozuměl jsem, zkus to znovu"
                        }
                    }
                    return@recordUtterance
                }
                // Claude odpovídá: Gemini nejdřív přepíše řeč na text
                app.io.execute {
                    val text = try { cz.stihnuto.panel.Transcribe.text(app, pcm) } catch (e: Exception) { "" .also {
                        app.main.post { status.text = e.message ?: "Přepis selhal" } } }
                    cz.stihnuto.panel.VoiceWake.log("přepis Gemini: „$text“")
                    cz.stihnuto.panel.VoiceWake.pause(false)
                    app.main.post { if (text.isNotBlank()) ask(text) else if (status.text == "Přemýšlím…") status.text = "Nerozuměl jsem, zkus to znovu" }
                }
            }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(ctx) && cz.stihnuto.panel.VoiceWake.captureCommand()) {
            return // Vosk: onWake ukáže „Poslouchám…“, povel přijde přes onCommand
        }
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            status.text = "Rozpoznávání řeči tu není. Zkus tlačítka vpravo."
            return
        }
        tts?.stop()
        cz.stihnuto.panel.VoiceWake.pause(true)
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status.text = "Poslouchám…"; mic.active = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { mic.level = rmsdB }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { mic.active = false; status.text = "Přemýšlím…" }
            override fun onError(error: Int) {
                cz.stihnuto.panel.VoiceWake.pause(false)
                mic.active = false
                status.text = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nerozuměl jsem, zkus to znovu"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Chybí oprávnění k mikrofonu"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Rozpoznávání nemá internet"
                    else -> "Chyba rozpoznávání ($error)"
                }
            }
            override fun onResults(results: Bundle?) {
                cz.stihnuto.panel.VoiceWake.pause(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) idle() else ask(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                    you.text = "„$it“"
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "cs-CZ")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        r.startListening(intent)
    }

    /** Tipy, co dělat s dětmi o víkendu — z Kudyznudy, vybere asistent. */
    private fun kidsWeekend() {
        you.text = "Co s dětmi o víkendu?"
        answer.text = ""
        status.text = "Hledám tipy na Kudyznudy…"
        cz.stihnuto.panel.VoiceWake.pause(true)
        app.io.execute {
            val (instruction, page) = try {
                val html = cz.stihnuto.panel.Http.text(
                    "https://www.kudyznudy.cz/kalendar-akci/akce-pro-deti/${app.settings.kznRegion}")
                val text = html
                    .replace(Regex("(?s)<script.*?</script>"), " ")
                    .replace(Regex("(?s)<style.*?</style>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ").trim().take(9000)
                ("V podkladu je obsah stránky Kudyznudy s akcemi pro děti. Vyber 3 až 5 akcí vhodných pro rodinu " +
                    "s dětmi na tento víkend a stručně je řekni (název, kdy a kde). Česky, krátce, bez odkazů.") to text
            } catch (e: Exception) {
                "Nepodařilo se načíst akce z Kudyznudy. Řekni 3 obecné tipy, co dělat s dětmi o víkendu v Praze." to ""
            }
            // Text z webu jde asistentovi bez nástrojů a mimo rozhovor — stránka tak nemůže
            // hodinám nic „přikázat“ (zatopit, pustit hudbu, přidat na nákup).
            assistant(app).askAboutText(instruction, page) { reply ->
                cz.stihnuto.panel.VoiceWake.pause(false)
                app.main.post { answer.text = reply; idle(); speak(reply) }
            }
        }
    }

    /** Zabudovaný český vtip (lepší než překlady z AI). */
    private fun tellJoke() {
        val j = cz.stihnuto.panel.Jokes.next(app)
        you.text = "Vtip"
        answer.text = j
        idle()
        speak(j)
    }

    fun ask(text: String) {
        if (cz.stihnuto.panel.Jokes.isRequest(text)) { tellJoke(); return }
        cz.stihnuto.panel.VoiceWake.log("ptám se: „$text“")
        you.text = "„$text“"
        answer.text = ""
        status.text = "Přemýšlím…"
        assistant(app).ask(text) { reply ->
            cz.stihnuto.panel.VoiceWake.log("odpověď: ${reply.take(60)}")
            app.main.post {
                answer.text = reply
                idle()
                speak(reply)
            }
        }
    }

    private fun speak(text: String) {
        val t = tts ?: return
        if (!ttsReady) return
        cz.stihnuto.panel.Speech.apply(app, t) // zvolený hlas a výška
        cz.stihnuto.panel.VoiceWake.pause(true) // ať hodiny neposlouchají samy sebe
        t.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                app.main.postDelayed({ cz.stihnuto.panel.VoiceWake.pause(false); cz.stihnuto.panel.VoiceWake.followUp() }, 400)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { cz.stihnuto.panel.VoiceWake.pause(false) }
        })
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "odpoved")
    }

    override fun onShow() {
        idle()
        if (tts == null) {
            tts = TextToSpeech(ctx) { st ->
                ttsReady = st == TextToSpeech.SUCCESS &&
                    tts?.setLanguage(Locale("cs", "CZ"))?.let { it >= TextToSpeech.LANG_AVAILABLE } == true
            }
        }
    }

    override fun onHide() {
        recognizer?.destroy(); recognizer = null
        // TTS zůstává — odpověď na hlasový povel se má přečíst i po přepnutí okna
    }

    override fun onDestroy() {
        recognizer?.destroy(); recognizer = null
        // jinak by po každé změně nastavení zůstalo viset další spojení s hlasovým enginem
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ttsReady = false
    }

    companion object {
        private var shared: Assistant? = null

        /** Jeden asistent pro okno i pro webové API — sdílí rozhovor. */
        fun assistant(app: App): Assistant = shared ?: Assistant(app).also { shared = it }
    }

    /** Kulaté tlačítko mikrofonu, při poslechu pulzuje podle hlasitosti. */
    private class MicButton(ctx: Context, val onTap: () -> Unit) : View(ctx) {
        var active = false
            set(v) { field = v; invalidate() }
        var level = 0f
            set(v) { field = v; if (active) invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val r = minOf(width, height) / 2f
            val cx = width / 2f
            val cy = height / 2f
            if (active) {
                p.color = 0x33FFC94A
                c.drawCircle(cx, cy, r * (0.85f + (level.coerceIn(0f, 10f) / 10f) * 0.15f), p)
            }
            p.color = if (active) Ui.ACCENT else Ui.CARD_HI
            c.drawCircle(cx, cy, r * 0.75f, p)
            // mikrofon
            p.color = if (active) Ui.BG else Ui.TEXT
            val k = r * 0.2f
            c.drawRoundRect(RectF(cx - k * 0.7f, cy - k * 1.6f, cx + k * 0.7f, cy + k * 0.4f), k, k, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = k * 0.3f
            c.drawArc(RectF(cx - k * 1.2f, cy - k * 0.9f, cx + k * 1.2f, cy + k * 1.1f), 0f, 180f, false, p)
            c.drawLine(cx, cy + k * 1.1f, cx, cy + k * 1.6f, p)
            p.style = Paint.Style.FILL
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) onTap()
            return true
        }
    }
}
