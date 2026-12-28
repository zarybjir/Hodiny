package cz.stihnuto.panel.pages

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import cz.stihnuto.panel.App
import cz.stihnuto.panel.Ui
import cz.stihnuto.panel.calendar.CalEvent
import java.time.LocalDate
import java.time.LocalDateTime

/** Kalendář: vlevo dnešní datum, vpravo nadcházející události po dnech. */
class CalendarPage(ctx: Context) : Page(ctx) {
    private val app = App.instance
    private val u = Ui.unit(ctx)
    private val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding((u * 6).toInt(), (u * 6).toInt(), (u * 5).toInt(), 0)
    }
    /** Tablet: týden v mřížce (7 sloupců) místo seznamu. */
    private val week: WeekView? = if (Ui.tablet) WeekView(ctx) else null
    override val view: View = week ?: root

    private val dayNum = Ui.text(ctx, "", u * 30, Ui.PRIMARY, Ui.BLACK)
    private val dayName = Ui.text(ctx, "", u * 7, Ui.TEXT, Ui.MEDIUM)
    private val month = Ui.text(ctx, "", u * 5, Ui.DIM, Ui.MEDIUM)
    private val clock = Ui.text(ctx, "", u * 9, Ui.TEXT, Ui.BLACK)
    private val list = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, (u * 10).toInt())
    }
    private val onChange = { render() }
    private val tick = object : Runnable {
        override fun run() {
            renderHeader()
            week?.invalidate()
            app.main.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    init {
        val left = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        left.addView(dayName)
        left.addView(dayNum)
        left.addView(month)
        left.addView(clock, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (u * 6).toInt() })
        root.addView(left, LinearLayout.LayoutParams((u * 52).toInt(), -1))
        root.addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }, LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun renderHeader() {
        val now = LocalDateTime.now()
        dayName.text = Ui.dayName(now.toLocalDate()).replaceFirstChar { it.uppercase() }
        dayNum.text = "${now.dayOfMonth}"
        month.text = Ui.dateLong(now.toLocalDate()).substringAfter(". ")
        clock.text = Ui.time(now)
    }

    private fun render() {
        week?.let { it.invalidate(); return }
        renderHeader()
        list.removeAllViews()
        val repo = app.calendar
        if (repo.urls.isEmpty()) {
            list.addView(note("Kalendář ještě není připojený. V nastavení (http://<ip-hodin>:8080) vlož " +
                "tajnou adresu ve formátu iCal z Google Kalendáře."))
            return
        }
        repo.error?.let { list.addView(note(it)) }
        if (!repo.loaded) {
            list.addView(note("Načítám…")); return
        }
        val events = repo.upcoming()
        if (events.isEmpty()) {
            list.addView(note("Žádné události na příštích 14 dní."))
            return
        }
        val today = LocalDate.now()
        events.groupBy { maxOf(it.start.toLocalDate(), today) }.entries.take(10).forEach { (day, evs) ->
            val label = when (day) {
                today -> "Dnes"
                today.plusDays(1) -> "Zítra"
                else -> "${Ui.dayName(day).replaceFirstChar { it.uppercase() }} ${day.dayOfMonth}. ${day.monthValue}."
            }
            list.addView(Ui.text(ctx, label, u * 4.5f, if (day == today) Ui.PRIMARY else Ui.DIM, Ui.MEDIUM),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = (u * 3).toInt(); bottomMargin = (u * 1.5f).toInt() })
            evs.forEach { list.addView(card(it), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (u * 1.5f).toInt() }) }
        }
    }

    private fun card(e: CalEvent): View {
        val now = LocalDateTime.now()
        val running = !e.allDay && e.start.isBefore(now) && e.end.isAfter(now)
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(if (running) Ui.CARD_HI else Ui.CARD, u * 3)
            setPadding((u * 3).toInt(), (u * 2.2f).toInt(), (u * 3).toInt(), (u * 2.2f).toInt())
        }
        row.addView(View(ctx).apply { background = Ui.rounded(if (e.allDay) Ui.GOOD else Ui.PRIMARY, u) },
            LinearLayout.LayoutParams((u * 1.2f).toInt(), (u * 8).toInt()))
        val time = when {
            e.allDay -> "celý den"
            running -> "probíhá · do ${Ui.time(e.end)}"
            else -> "${Ui.time(e.start)} – ${Ui.time(e.end)}"
        }
        row.addView(Ui.text(ctx, time, u * 4.2f, Ui.DIM, Ui.MEDIUM),
            LinearLayout.LayoutParams((u * 24).toInt(), -2).apply { leftMargin = (u * 3).toInt() })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(ctx, e.title, u * 5f, Ui.TEXT, Ui.MEDIUM).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        if (e.location.isNotBlank()) col.addView(Ui.text(ctx, e.location, u * 3.6f, Ui.DIM).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    private fun note(t: String) = Ui.text(ctx, t, u * 4.5f, Ui.DIM).apply { setPadding(0, (u * 3).toInt(), 0, 0) }

    override fun onShow() {
        app.calendar.listen(onChange)
        app.calendar.refresh()
        app.main.post(tick)
    }

    /** Týden od dneška: sloupec na den, události pod sebou (celodenní zeleně, ostatní modře). */
    private class WeekView(ctx: Context) : View(ctx) {
        private val u = Ui.unit(ctx)
        private val head = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM)
        private val clock = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM, android.graphics.Paint.Align.RIGHT)
        private val dayP = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM, android.graphics.Paint.Align.CENTER)
        private val time = Ui.paint(Ui.DIM, 1f, Ui.REGULAR)
        private val title = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM)
        private val more = Ui.paint(Ui.DIM, 1f, Ui.REGULAR)
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val r = android.graphics.RectF()

        /** Rozdělí text do řádků široké nejvýš [maxW] (nejvýš [lines], poslední s výpustkou). */
        private fun wrap(t: String, p: android.graphics.Paint, maxW: Float, lines: Int): List<String> {
            val out = mutableListOf<String>()
            var rest = t.trim()
            while (rest.isNotEmpty() && out.size < lines) {
                var n = p.breakText(rest, true, maxW, null).coerceAtLeast(1)
                if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
                var line = rest.substring(0, n).trim()
                rest = rest.substring(n).trim()
                if (out.size == lines - 1 && rest.isNotEmpty()) {
                    while (line.length > 1 && p.measureText("$line…") > maxW) line = line.dropLast(1)
                    line = line.trimEnd() + "…"
                }
                out += line
            }
            return out
        }

        override fun onDraw(c: android.graphics.Canvas) {
            val app = App.instance
            val w = width.toFloat(); val h = height.toFloat()
            val pad = u * 4f
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            head.textSize = u * 5.4f
            c.drawText(Ui.dateLong(today).replaceFirstChar { it.uppercase() }, pad, pad + u * 4.4f, head)
            clock.textSize = u * 5.4f
            c.drawText(Ui.time(now), w - pad, pad + u * 4.4f, clock)

            val repo = app.calendar
            val msg = when {
                repo.urls.isEmpty() -> "Kalendář ještě není připojený. V nastavení panelu na webu vlož tajnou adresu iCal z Google Kalendáře."
                !repo.loaded -> "Načítám…"
                else -> null
            }
            if (msg != null) {
                time.textSize = u * 4f
                wrap(msg, time, w - pad * 2, 3).forEachIndexed { i, l -> c.drawText(l, pad, pad + u * 14 + i * u * 6, time) }
                return
            }

            val gap = u * 1.6f
            val top = pad + u * 9f
            val colW = (w - pad * 2 - gap * 6) / 7
            val events = repo.events
            for (k in 0 until 7) {
                val d = today.plusDays(k.toLong())
                val x = pad + k * (colW + gap)
                // hlavička dne
                r.set(x, top, x + colW, top + u * 7.5f)
                fill.color = if (k == 0) 0xFF2B3A55.toInt() else Ui.CARD
                c.drawRoundRect(r, u * 2.4f, u * 2.4f, fill)
                dayP.textSize = u * 3.6f
                dayP.color = if (k == 0) Ui.PRIMARY else if (d.dayOfWeek.value >= 6) Ui.ACCENT else Ui.TEXT
                val label = when (k) { 0 -> "Dnes ${d.dayOfMonth}."; 1 -> "Zítra ${d.dayOfMonth}."; else -> "${Ui.dayShort(d)} ${d.dayOfMonth}. ${d.monthValue}." }
                c.drawText(label, x + colW / 2, r.centerY() + u * 1.3f, dayP)

                // události toho dne
                val dayStart = d.atStartOfDay()
                val dayEnd = dayStart.plusDays(1)
                val list = events.filter { it.start.isBefore(dayEnd) && (it.end.isAfter(dayStart) || (it.allDay && it.start.toLocalDate() == d)) }
                    .sortedWith(compareBy({ !it.allDay }, { it.start }))
                var y = r.bottom + gap
                val bottom = h - pad
                val inner = colW - u * 4f
                for ((i, e) in list.withIndex()) {
                    time.textSize = u * 2.9f
                    title.textSize = u * 3.3f
                    val tl = wrap(e.title, title, inner, 3)
                    val ch = u * 2.4f + u * 3.6f + tl.size * u * 4.3f + u * 1.6f
                    val left = list.size - i
                    if (y + ch > bottom - (if (left > 1) u * 5 else 0f)) {
                        more.textSize = u * 3f
                        c.drawText("+ $left další", x + u * 1.5f, y + u * 3.5f, more)
                        break
                    }
                    val running = !e.allDay && e.start.isBefore(now) && e.end.isAfter(now)
                    r.set(x, y, x + colW, y + ch)
                    fill.color = if (running) Ui.CARD_HI else Ui.CARD
                    c.drawRoundRect(r, u * 2f, u * 2f, fill)
                    fill.color = if (e.allDay) Ui.GOOD else Ui.PRIMARY
                    r.set(x + u * 1.2f, y + u * 1.6f, x + u * 1.9f, y + ch - u * 1.6f)
                    c.drawRoundRect(r, u * 0.4f, u * 0.4f, fill)
                    val tx = x + u * 3f
                    val past = !e.allDay && !e.end.isAfter(now)
                    time.color = if (running) Ui.PRIMARY else Ui.DIM
                    val tt = when {
                        e.allDay -> "celý den"
                        running -> "teď · do ${Ui.time(e.end)}"
                        e.start.toLocalDate() != d -> "do ${Ui.time(e.end)}"
                        else -> "${Ui.time(e.start)} – ${Ui.time(e.end)}"
                    }
                    c.drawText(tt, tx, y + u * 4.6f, time)
                    title.color = if (past) Ui.DIM else Ui.TEXT
                    tl.forEachIndexed { j, l -> c.drawText(l, tx, y + u * 4.6f + u * 4.6f + j * u * 4.3f, title) }
                    y += ch + gap
                }
                if (list.isEmpty()) {
                    more.textSize = u * 3f
                    c.drawText("volno", x + u * 1.5f, y + u * 3.5f, more)
                }
            }
            repo.error?.let {
                time.textSize = u * 3f; time.color = Ui.HEAT
                c.drawText(it, pad, h - u * 1.5f, time)
            }
        }
    }

    override fun onHide() {
        app.calendar.unlisten(onChange)
        app.main.removeCallbacks(tick)
    }
}
