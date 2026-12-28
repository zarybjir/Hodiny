package cz.stihnuto.panel

import android.content.Context

/** Veškeré nastavení. Mění se přes webovou stránku http://<ip-hodin>:8080. */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("panel", Context.MODE_PRIVATE)
    private val res = ctx.resources

    /** Režim tablet: „auto“ = podle velikosti displeje, „on“ / „off“ = ručně. */
    var tabletMode: String by str("tablet_mode", "auto")

    /** Běží na tabletu (velký displej): jiné rozvržení oken, boční lišta, menší písmo. */
    val tablet: Boolean
        get() = when (tabletMode) {
            "on" -> true
            "off" -> false
            else -> res.configuration.smallestScreenWidthDp >= 600
        }

    var place: String by str("place", "Praha")
    var lat: Double by dbl("lat", 50.0755)
    var lon: Double by dbl("lon", 14.4378)

    /** Pořadí oken, oddělené čárkou. Okno, které tu není, se nezobrazí. Hodiny a tablet mají každý své. */
    var pages: String
        get() = if (tablet) tabletPages else clockPages
        set(v) { if (tablet) tabletPages = v else clockPages = v }
    private var clockPages: String by str("pages", "clock,calendar,weather,hourly,radar,music,heating,air,claude")
    private var tabletPages: String by str("tablet_pages", "overview,forecast,radar,home,music,ytmusic,claude")

    /** Odkazy na kalendáře ve formátu iCal (.ics), každý na nový řádek. */
    var calendarUrls: String by str("calendar_urls", "")
    var homePage: String
        get() = if (tablet) tabletHome else clockHome
        set(v) { if (tablet) tabletHome = v else clockHome = v }
    private var clockHome: String by str("home_page", "clock")
    private var tabletHome: String by str("tablet_home", "overview")
    /** Pořadí vtipů (první = „Brutopýr"). */
    var jokeIndex: Int by int("joke_index", 0)
    /** Region pro tipy na akce pro děti (Kudyznudy). */
    var kznRegion: String by str("kzn_region", "hlavni-mesto-praha")
    /** Vzhled hlavního okna: „column“ = sloupec s hodinovkou vpravo, „graph“ = velký čas a graf po hodinách. */
    var clockLayout: String by str("clock_layout", "column")
    /** Horní lišta s kartami pro rychlé přepínání oken. */
    var topBar: Boolean
        get() = p.getBoolean("top_bar", false)
        set(v) { p.edit().putBoolean("top_bar", v).apply() }
    /** Po kolika minutách bez dotyku se vrátit na domovské okno (0 = nikdy). */
    var idleMinutes: Int by int("idle_minutes", 3)

    var tapoUser: String by str("tapo_user", "")
    var tapoPass: String by str("tapo_pass", "")
    var hubIp: String by str("hub_ip", "10.0.0.139")
    /**
     * Hub už jednou prokázal, že umí zabezpečený protokol KLAP. Od té chvíle se starší
     * přihlášení (které posílá heslo protistraně) nezkouší — jinak by šlo podvrženým
     * „hubem" heslo vylákat. Vynuluje se jen novým přihlášením přímo na hodinách.
     */
    var hubKlap: Boolean
        get() = p.getBoolean("hub_klap", false)
        set(v) { p.edit().putBoolean("hub_klap", v).apply() }
    var heatStep: Double by dbl("heat_step", 0.5)
    /** Scény topení: {"Doma": {"<id hlavice>": 21.0, "*": 21.0}, …}; "*" = výchozí pro ostatní. */
    var heatScenes: String by str("heat_scenes", "")

    /**
     * Čistička vzduchu Electrolux (developer.electrolux.one): API klíč, access a refresh token.
     * Tokeny se samy obnovují a ukládají; refresh token se při tom mění.
     */
    var elxApiKey: String by str("elx_api_key", "")
    var elxAccessToken: String by str("elx_access_token", "")
    var elxRefreshToken: String by str("elx_refresh_token", "")

    /** claude | gemini */
    var aiProvider: String by str("ai_provider", "claude")
    var geminiKey: String by str("gemini_key", "")
    var geminiModel: String by str("gemini_model", "gemini-flash-lite-latest")
    var anthropicKey: String by str("anthropic_key", "")
    var claudeModel: String by str("claude_model", "claude-opus-5-5")

    /** Prázdné = vlastní radar (RainViewer). Jinak se otevře tahle webová stránka. */
    var radarUrl: String by str("radar_url", "")
    var radarZoom: Int by int("radar_zoom", 7)

    /** Hlasová aktivace (offline poslouchání na frázi). */
    var voiceWake: Boolean
        get() = p.getBoolean("voice_wake", false)
        set(v) { p.edit().putBoolean("voice_wake", v).apply() }
    var wakePhrase: String by str("wake_phrase", "prosím")
    /** vosk = fráze offline; gemini = fráze, poslouchá Gemini; free = bez fráze, Gemini pozná, že mluvíš na hodiny. */
    var voiceMode: String by str("voice_mode", "vosk")
    /** Vstup mikrofonu (MediaRecorder.AudioSource), vybraný testem mikrofonu. */
    var micSource: Int by int("mic_source", android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION)

    /** Hlas asistenta (jméno hlasu z enginu; prázdné = výchozí) a jeho výška 50–150 %. */
    var ttsVoice: String by str("tts_voice", "")
    var ttsPitch: Int by int("tts_pitch", 100)

    /** Jas přes den 1–100 %, 0 = nechat automatiku hodin. */
    var dayBrightness: Int by int("day_brightness", 0)
    var nightFrom: Int by int("night_from", 22)
    var nightTo: Int by int("night_to", 5)
    /** Jas v noci 1–100 %, 0 = neměnit (noční ztlumení vypnuto). */
    var nightBrightness: Int by int("night_brightness", 0)

    /** Okno Aplikace je vždy poslední — přes něj jdou aktualizace. */
    init {
        if (p.getInt("pages_version", 1) < 2) {
            val saved = p.getString("pages", null)
            if (saved != null && "calendar" !in saved) {
                p.edit().putString("pages", saved.replaceFirst("clock", "clock,calendar")).apply()
            }
            p.edit().putInt("pages_version", 2).apply()
        }
        // nové okno Vzduch (čistička) hned za Topení
        if (p.getInt("pages_version", 1) < 3) {
            val saved = p.getString("pages", null)
            if (saved != null && "air" !in saved.split(',')) {
                val list = saved.split(',').map { it.trim() }.toMutableList()
                val at = list.indexOf("heating").let { if (it >= 0) it + 1 else list.size }
                list.add(at, "air")
                p.edit().putString("pages", list.joinToString(",")).apply()
            }
            p.edit().putInt("pages_version", 3).apply()
        }
        // tablet: bez kalendáře, s YouTube Music hned za Hudbou
        if (p.getInt("tablet_pages_version", 1) < 2) {
            p.getString("tablet_pages", null)?.let { saved ->
                val list = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "calendar" }.toMutableList()
                if ("ytmusic" !in list) list.add(list.indexOf("music").let { if (it >= 0) it + 1 else list.size }, "ytmusic")
                p.edit().putString("tablet_pages", list.joinToString(",")).apply()
            }
            p.edit().putInt("tablet_pages_version", 2).apply()
        }
        // noční ztlumení podsvícení zrušeno
        if (p.getInt("night_version", 1) < 3) {
            p.edit().putInt("night_brightness", 0).putInt("night_version", 3).apply()
        }
        // aktivační slovo zjednodušeno na „prosím" (dřív „prosím Pepo")
        if (p.getInt("wake_version", 1) < 2) {
            if (p.getString("wake_phrase", null) == "prosím Pepo") p.edit().putString("wake_phrase", "prosím").apply()
            p.edit().putInt("wake_version", 2).apply()
        }
        // noční ztlumení nově do 5:00 (dřív do 7:00)
        if (p.getInt("night_version", 1) < 2) {
            if (p.getInt("night_to", 5) == 7) p.edit().putInt("night_to", 5).apply()
            p.edit().putInt("night_version", 2).apply()
        }
    }

    fun pageList(): List<String> =
        pages.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "apps" } + "apps"

    // --- jednoduché delegáty nad SharedPreferences
    private fun str(key: String, def: String) = Pref({ p.getString(key, def) ?: def }) {
        p.edit().putString(key, it).apply()
    }

    private fun int(key: String, def: Int) = Pref({ p.getInt(key, def) }) {
        p.edit().putInt(key, it).apply()
    }

    private fun dbl(key: String, def: Double) =
        Pref({ p.getString(key, null)?.toDoubleOrNull() ?: def }) {
            p.edit().putString(key, it.toString()).apply()
        }

    class Pref<T>(val get: () -> T, val set: (T) -> Unit) {
        operator fun getValue(thisRef: Any?, prop: kotlin.reflect.KProperty<*>): T = get()
        operator fun setValue(thisRef: Any?, prop: kotlin.reflect.KProperty<*>, v: T) = set(v)
    }
}
