package cz.stihnuto.panel.pages

import android.content.Context
import android.view.View

/**
 * Jedno okno panelu.
 *
 * Nové okno přidáš takhle:
 *  1. napiš třídu, která dědí z [Page] (vzor: [ClockPage]),
 *  2. přidej jeden řádek do [Pages.all],
 *  3. v nastavení (http://<ip-hodin>:8080) ho zařaď do pořadí oken.
 */
abstract class Page(val ctx: Context) {
    abstract val view: View

    /** Okno se právě ukázalo — začni obnovovat data. */
    open fun onShow() {}

    /** Okno zmizelo — přestaň obnovovat, uvolni paměť. */
    open fun onHide() {}

    /** Okno se zahazuje (přestavba oken po změně nastavení) — uvolni, co drží systémové služby. */
    open fun onDestroy() {}
}

object Pages {
    class Info(val title: String, val create: (Context) -> Page)

    val all: Map<String, Info> = linkedMapOf(
        "clock" to Info("Hodiny") { ClockPage(it) },
        "calendar" to Info("Kalendář") { CalendarPage(it) },
        "weather" to Info("Počasí") { WeatherPage(it) },
        "hourly" to Info("Po hodinách") { HourlyPage(it) },
        "radar" to Info("Radar") { RadarPage(it) },
        "music" to Info("Hudba") { MusicPage(it) },
        "heating" to Info("Topení") { HeatingPage(it) },
        "air" to Info("Vzduch") { AirPage(it) },
        "claude" to Info("Claude") { ClaudePage(it) },
        "apps" to Info("Aplikace") { AppsPage(it) },
        // jen pro tablet: víc věcí na jedné obrazovce
        "overview" to Info("Přehled") { OverviewPage(it) },
        "forecast" to Info("Počasí a předpověď") { SplitPage(it, vertical = true, WeatherPage(it), HourlyPage(it), 0.56f) },
        "home" to Info("Domov (topení a vzduch)") { SplitPage(it, vertical = false, HeatingPage(it), AirPage(it), 0.57f) },
    )

    /** Okna, která dávají smysl jen na velkém displeji. */
    val TABLET_ONLY = setOf("overview", "forecast", "home")

    /** Okna, která jdou v daném režimu vybrat do pořadí. */
    fun available(tablet: Boolean): List<String> =
        all.keys.filter { tablet || it !in TABLET_ONLY }

    /** Kde hledat okno, které v pořadí není (tablet má topení a vzduch spojené v Domov atd.). */
    fun alias(id: String): List<String> = when (id) {
        "clock" -> listOf("overview")
        "weather", "hourly" -> listOf("forecast")
        "heating", "air" -> listOf("home")
        "overview" -> listOf("clock")
        "forecast" -> listOf("weather", "hourly")
        "home" -> listOf("heating", "air")
        else -> emptyList()
    }
}

/** Dvě okna vedle sebe (nebo pod sebou) jako jedno — pro tablet. */
class SplitPage(ctx: Context, vertical: Boolean, private val a: Page, private val b: Page, ratio: Float) : Page(ctx) {
    override val view: View = android.widget.LinearLayout(ctx).apply {
        orientation = if (vertical) android.widget.LinearLayout.VERTICAL else android.widget.LinearLayout.HORIZONTAL
        val gap = (cz.stihnuto.panel.Ui.unit(ctx) * 1.5f).toInt()
        fun lp(w: Float, first: Boolean) =
            (if (vertical) android.widget.LinearLayout.LayoutParams(-1, 0, w) else android.widget.LinearLayout.LayoutParams(0, -1, w))
                .apply { if (!first) { if (vertical) topMargin = gap else leftMargin = gap } }
        addView(a.view, lp(ratio, true))
        addView(b.view, lp(1f - ratio, false))
    }

    override fun onShow() { a.onShow(); b.onShow() }
    override fun onHide() { a.onHide(); b.onHide() }
    override fun onDestroy() { a.onDestroy(); b.onDestroy() }
}
