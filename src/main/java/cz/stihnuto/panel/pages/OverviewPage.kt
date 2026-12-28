package cz.stihnuto.panel.pages

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import cz.stihnuto.panel.App
import cz.stihnuto.panel.Ui
import cz.stihnuto.panel.purifier.Purifier
import cz.stihnuto.panel.weather.WeatherApi
import cz.stihnuto.panel.weather.WeatherIcon
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Přehled pro tablet — všechno důležité na jedné obrazovce:
 * nahoře velký čas s proužkem kvality vzduchu a počasí teď, uprostřed graf dneška
 * a zítřka (teplota, srážky, vítr), dole kalendář, topení, vzduch a co hraje.
 * Klepnutí na kartu otevře její okno; hudba má tlačítka přímo na kartě.
 */
class OverviewPage(ctx: Context) : Page(ctx) {
    private val app = App.instance
    private val airBar = ClockPage.AirBar(ctx)
    private val board = Board(ctx, airBar)
    override val view: View = FrameLayout(ctx).apply {
        addView(board, FrameLayout.LayoutParams(-1, -1))
        addView(airBar, FrameLayout.LayoutParams(-1, -1))
    }

    /** Překreslí se jednou za minutu (čas bez sekund) a při nových datech. */
    private val tick = object : Runnable {
        override fun run() {
            board.invalidate()
            app.main.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L + 50)
        }
    }
    private val onData = { board.invalidate() }
    private val onAir = { airBar.update(app.purifier.data); board.invalidate() }

    override fun onShow() {
        app.main.post(tick)
        app.weather.listen(onData)
        app.calendar.listen(onData)
        app.heating.listen(onData)
        app.media.listen(onData)
        app.purifier.listen(onAir)
        app.heating.refresh()
        airBar.running = true
    }

    override fun onHide() {
        app.main.removeCallbacks(tick)
        app.weather.unlisten(onData)
        app.calendar.unlisten(onData)
        app.heating.unlisten(onData)
        app.media.unlisten(onData)
        app.purifier.unlisten(onAir)
        airBar.running = false
    }

    private class Board(ctx: Context, private val airBar: ClockPage.AirBar) : View(ctx) {
        private val app = App.instance
        private val u = Ui.unit(ctx)
        private val graph = ClockGraph(u)

        private val hours = Ui.paint(Ui.PRIMARY, 1f, Ui.BLACK)
        private val minutes = Ui.paint(Ui.TEXT, 1f, Ui.BLACK)
        private val big = Ui.paint(Ui.TEXT, 1f, Ui.LIGHT)
        private val title = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM)
        private val text = Ui.paint(Ui.TEXT, 1f, Ui.MEDIUM)
        private val dim = Ui.paint(Ui.DIM, 1f, Ui.REGULAR)
        private val right = Ui.paint(Ui.DIM, 1f, Ui.MEDIUM, Paint.Align.RIGHT)
        private val center = Ui.paint(Ui.DIM, 1f, Ui.REGULAR, Paint.Align.CENTER)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val tmp = RectF()

        // karty (kvůli klepnutí)
        private val clockR = RectF()
        private val weatherR = RectF()
        private val graphR = RectF()
        private val calR = RectF()
        private val heatR = RectF()
        private val airR = RectF()
        private val musicR = RectF()
        private val prevR = RectF()
        private val playR = RectF()
        private val nextR = RectF()

        private var fitKey = ""
        private var fitSize = 0f

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val g = u * 2.2f
            val topH = h * 0.37f
            val graphH = h * 0.285f
            val botH = h - topH - graphH - g * 4
            val clockW = (w - g * 3) * 0.48f
            clockR.set(g, g, g + clockW, g + topH)
            weatherR.set(clockR.right + g, g, w - g, g + topH)
            graphR.set(g, clockR.bottom + g, w - g, clockR.bottom + g + graphH)
            val cw = (w - g * 5) / 4
            val by = graphR.bottom + g
            calR.set(g, by, g + cw, by + botH)
            heatR.set(calR.right + g, by, calR.right + g + cw, by + botH)
            airR.set(heatR.right + g, by, heatR.right + g + cw, by + botH)
            musicR.set(airR.right + g, by, w - g, by + botH)

            drawClock(c, clockR)
            drawWeather(c, weatherR)
            drawGraph(c, graphR)
            drawCalendar(c, calR)
            drawHeating(c, heatR)
            drawAir(c, airR)
            drawMusic(c, musicR)
        }

        private fun card(c: Canvas, r: RectF) {
            fill.color = Ui.CARD
            c.drawRoundRect(r, u * 3.2f, u * 3.2f, fill)
        }

        /** Zkrátí text na šířku (s výpustkou). */
        private fun fit(s: String, p: Paint, maxW: Float): String {
            if (p.measureText(s) <= maxW) return s
            var t = s
            while (t.length > 1 && p.measureText("$t…") > maxW) t = t.dropLast(1)
            return t.trimEnd() + "…"
        }

        // --- čas a datum, pod časem proužek kvality vzduchu
        private fun drawClock(c: Canvas, r: RectF) {
            card(c, r)
            val pad = u * 4.5f
            val now = LocalDateTime.now()
            title.textSize = u * 4.6f; title.color = Ui.TEXT
            val dateBase = r.top + pad + u * 3.6f
            c.drawText(fit(Ui.dateLong(now.toLocalDate()).replaceFirstChar { it.uppercase() }, title, r.width() - pad * 2),
                r.left + pad, dateBase, title)

            val barH = u * 1.7f
            val barY = r.bottom - pad - barH
            val key = "${r.width()}x${r.height()}"
            if (key != fitKey) {
                var s = r.height() * 0.6f
                fun widthAt(): Float { hours.textSize = s; minutes.textSize = s; return hours.measureText("00") + minutes.measureText(":00") }
                while ((widthAt() > r.width() - pad * 2 || s * 0.711f > (barY - dateBase) * 0.72f) && s > 10) s *= 0.97f
                fitSize = s; fitKey = key
            }
            hours.textSize = fitSize; minutes.textSize = fitSize
            val cap = fitSize * 0.711f
            val base = (dateBase + barY) / 2 + cap / 2
            val hh = "${now.hour}"
            c.drawText(hh, r.left + pad - fitSize * 0.03f, base, hours)
            c.drawText(":%02d".format(now.minute), r.left + pad - fitSize * 0.03f + hours.measureText(hh), base, minutes)
            airBar.place(r.left + pad, barY, r.right - pad, barY + barH)
        }

        // --- počasí teď
        private fun drawWeather(c: Canvas, r: RectF) {
            card(c, r)
            val pad = u * 4.5f
            val wx = app.weather.data
            if (wx == null) {
                dim.textSize = u * 3.6f
                c.drawText(fit(app.weather.error ?: "Načítám počasí…", dim, r.width() - pad * 2), r.left + pad, r.centerY(), dim)
                return
            }
            val cur = wx.current
            val today = wx.days.firstOrNull()
            val iconS = minOf(u * 14f, r.height() * 0.3f)
            WeatherIcon.draw(c, cur.code, cur.isDay, r.left + pad + iconS / 2, r.top + pad + iconS / 2, iconS)
            big.textSize = iconS * 1.15f
            c.drawText(Ui.deg(cur.temp), r.left + pad + iconS + u * 3, r.top + pad + iconS * 0.9f, big)
            // vpravo nahoře místo a východ/západ slunce
            right.textSize = u * 3.2f; right.color = Ui.DIM
            c.drawText(app.settings.place, r.right - pad, r.top + pad + u * 3, right)
            today?.let { d ->
                val sun = listOfNotNull(d.sunrise?.let { "↑ ${Ui.time(it)}" }, d.sunset?.let { "↓ ${Ui.time(it)}" }).joinToString("   ")
                if (sun.isNotEmpty()) c.drawText(sun, r.right - pad, r.top + pad + u * 8, right)
            }
            dim.textSize = u * 3.8f
            c.drawText(fit("${WeatherApi.describe(cur.code)} · pocitově ${Ui.deg(cur.feels)}", dim, r.width() - pad * 2),
                r.left + pad, r.top + r.height() * 0.5f, dim)

            val stats = listOf(
                "dnes" to (today?.let { "${Ui.deg(it.max)} / ${Ui.deg(it.min)}" } ?: "–"),
                "srážky" to (today?.let { "${Ui.num(it.precipSum)} mm" } ?: "–"),
                "vítr" to (today?.let { "až ${Math.round(it.windMax)} km/h" } ?: "${Math.round(cur.wind)} km/h"),
                "vlhkost" to "${cur.humidity} %",
            )
            val colW = (r.width() - pad * 2) / 2
            val row0 = r.top + r.height() * 0.64f
            val rowH = (r.bottom - pad - row0) / 2
            stats.forEachIndexed { i, (l, v) ->
                val x = r.left + pad + (i % 2) * colW
                val y = row0 + (i / 2) * rowH
                dim.textSize = u * 3.1f
                c.drawText(l, x, y, dim)
                text.textSize = u * 4.6f; text.color = Ui.TEXT
                c.drawText(v, x, y + u * 5.4f, text)
            }
        }

        // --- graf dneška a zítřka (stejný jako na hodinách, větší a se všemi hodinami)
        private fun drawGraph(c: Canvas, r: RectF) {
            val bmp = graph.graphBitmap(r.width().toInt(), r.height().toInt(), r.height() * 1.6f, 0.1f)
            if (bmp == null) {
                card(c, r)
                center.textSize = u * 3.6f
                c.drawText(app.weather.error ?: "Načítám počasí…", r.centerX(), r.centerY(), center)
                return
            }
            c.drawBitmap(bmp, r.left, r.top, null)
        }

        /** Nadpis karty a kolik řádků se pod něj vejde. */
        private fun cardTitle(c: Canvas, r: RectF, t: String): Int {
            card(c, r)
            val pad = u * 4f
            dim.textSize = u * 3.2f
            c.drawText(fit(t, dim, r.width() - pad * 2), r.left + pad, r.top + pad + u * 2.4f, dim)
            return ((r.bottom - pad - rowY(r, 0) + u * 1.2f) / rowH()).toInt().coerceIn(0, 6)
        }

        private fun rowH() = u * 6.4f
        private fun rowY(r: RectF, i: Int) = r.top + u * 4f + u * 9.5f + i * rowH()

        private fun note(c: Canvas, r: RectF, t: String) {
            val pad = u * 4f
            dim.textSize = u * 3.3f
            // až tři řádky textu
            var rest = t
            var y = rowY(r, 0)
            repeat(3) {
                if (rest.isEmpty()) return
                var n = dim.breakText(rest, true, r.width() - pad * 2, null)
                if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
                c.drawText(rest.substring(0, n).trim(), r.left + pad, y, dim)
                rest = rest.substring(n).trim()
                y += u * 5f
            }
        }

        // --- kalendář: nejbližší události
        private fun drawCalendar(c: Canvas, r: RectF) {
            val rows = cardTitle(c, r, "Kalendář")
            val cal = app.calendar
            if (cal.urls.isEmpty()) { note(c, r, "Kalendář není nastavený (nastavení panelu na webu)."); return }
            val list = cal.upcoming()
            if (list.isEmpty()) { note(c, r, cal.error ?: if (cal.loaded) "Žádné události." else "Načítám…"); return }
            val pad = u * 4f
            val now = LocalDateTime.now()
            val today = LocalDate.now()
            list.take(rows).forEachIndexed { i, e ->
                val y = rowY(r, i)
                fill.color = Ui.PRIMARY
                tmp.set(r.left + pad, y - u * 3.6f, r.left + pad + u * 0.6f, y + u * 1f)
                c.drawRoundRect(tmp, u * 0.3f, u * 0.3f, fill)
                val d = e.start.toLocalDate()
                val day = when {
                    !d.isAfter(today) -> ""
                    d == today.plusDays(1) -> "zítra"
                    else -> Ui.dayShort(d)
                }
                val time = when {
                    e.allDay -> if (day.isEmpty()) "dnes" else ""
                    e.start.isBefore(now) -> "teď"
                    else -> Ui.time(e.start)
                }
                val label = listOf(day, time).filter { it.isNotEmpty() }.joinToString(" ")
                val x = r.left + pad + u * 2.2f
                dim.textSize = u * 3.3f
                c.drawText(label, x, y, dim)
                text.textSize = u * 3.4f; text.color = Ui.TEXT
                val tx = x + dim.measureText(label) + u * 1.6f
                c.drawText(fit(e.title, text, r.right - pad - tx), tx, y, text)
            }
        }

        // --- topení: hlavice, teplota → cíl
        private fun drawHeating(c: Canvas, r: RectF) {
            val repo = app.heating
            val scene = repo.activeScene()
            val head = "Topení" + (scene?.let { s -> " · ${s.name}" + if (s.off) "" else " ${Ui.num(repo.sceneLabelTemp(s))}°" } ?: "")
            val rows = cardTitle(c, r, head)
            if (!repo.configured) { note(c, r, "Hub není připojený — otevři Domov a klepni na Přihlášení."); return }
            val valves = repo.children.filter { it.isValve }
            if (valves.isEmpty()) { note(c, r, repo.searchStatus.ifEmpty { repo.error ?: if (repo.loaded) "Žádné hlavice." else "Načítám…" }); return }
            val pad = u * 4f
            val shown = if (valves.size > rows) rows - 1 else rows
            valves.take(shown).forEachIndexed { i, v ->
                val y = rowY(r, i)
                val hot = v.on && v.heating
                right.textSize = u * 3.4f
                val target = if (!v.online) "offline" else if (v.on) "${Ui.num(v.targetTemp)}°" else "vyp."
                right.color = if (hot) Ui.SKY else Ui.DIM
                c.drawText(target, r.right - pad, y, right)
                val tw = right.measureText(target)
                right.color = Ui.DIM
                val curT = "${Ui.num(v.currentTemp)}° → "
                c.drawText(curT, r.right - pad - tw, y, right)
                val used = tw + right.measureText(curT) + u * 2
                text.textSize = u * 3.4f; text.color = if (v.online) Ui.TEXT else Ui.DIM
                c.drawText(fit(v.name.replaceFirstChar { it.uppercase() }, text, r.width() - pad * 2 - used), r.left + pad, y, text)
            }
            if (valves.size > shown) {
                dim.textSize = u * 3.1f
                c.drawText("+ ${valves.size - shown} další", r.left + pad, rowY(r, shown), dim)
            }
        }

        // --- vzduch: čidla čističky s barevnou tečkou podle kvality
        private fun drawAir(c: Canvas, r: RectF) {
            val repo = app.purifier
            val p = repo.data
            val mode = when {
                p == null -> ""
                !p.online -> " · offline"
                !p.on -> " · vypnutá"
                p.auto -> " · ${p.workmode} ${p.fan ?: ""}".trimEnd()
                else -> " · rychlost ${p.fan ?: "?"}"
            }
            val rows = cardTitle(c, r, "Vzduch$mode")
            if (!repo.configured) { note(c, r, "Čistička není připojená (nastavení panelu na webu)."); return }
            if (p == null) { note(c, r, repo.error ?: "Načítám…"); return }
            class Row(val label: String, val value: String, val level: Int?)
            val list = listOfNotNull(
                p.pm25?.let { Row("Prach PM2.5", "${Math.round(it)} µg/m³", Purifier.levelPm25(it)) },
                p.tvoc?.let { Row("Těkavé látky", "${Math.round(it)} ppb", Purifier.levelTvoc(it)) },
                p.co2?.let { Row("CO₂", "${Math.round(it)} ppm", Purifier.levelCo2(it)) },
                p.humidity?.let { Row("Vlhkost", "${Math.round(it)} %", null) },
                p.temp?.let { Row("Teplota", "${Ui.num(it)} °C", null) },
                p.pm10?.let { Row("Prach PM10", "${Math.round(it)} µg/m³", Purifier.levelPm10(it)) },
            )
            val pad = u * 4f
            list.take(rows).forEachIndexed { i, row ->
                val y = rowY(r, i)
                fill.color = row.level?.let { AirPage.levelColor(it) } ?: Ui.FAINT
                c.drawCircle(r.left + pad + u * 1f, y - u * 1.2f, u * 1f, fill)
                right.textSize = u * 3.4f; right.color = Ui.DIM
                c.drawText(row.value, r.right - pad, y, right)
                text.textSize = u * 3.4f; text.color = Ui.TEXT
                val x = r.left + pad + u * 3.2f
                c.drawText(fit(row.label, text, r.right - pad - right.measureText(row.value) - u * 2 - x), x, y, text)
            }
        }

        // --- hudba: co hraje a tlačítka
        private fun drawMusic(c: Canvas, r: RectF) {
            val m = app.media
            val t = m.title
            cardTitle(c, r, if (t != null) "Hraje v ${m.appName ?: "přehrávači"}" else "Hudba")
            val pad = u * 4f
            val artS = u * 11f
            val ay = r.top + pad + u * 5.5f
            tmp.set(r.left + pad, ay, r.left + pad + artS, ay + artS)
            val art = m.art
            if (art != null && !art.isRecycled) {
                c.save()
                path.reset(); path.addRoundRect(tmp, u * 1.6f, u * 1.6f, Path.Direction.CW)
                c.clipPath(path)
                c.drawBitmap(art, null, tmp, null)
                c.restore()
            } else {
                fill.color = 0xFF3A4A6B.toInt()
                c.drawRoundRect(tmp, u * 1.6f, u * 1.6f, fill)
                drawNote(c, tmp.centerX(), tmp.centerY(), artS * 0.32f)
            }
            val tx = tmp.right + u * 3
            val tw = r.right - pad - tx
            text.textSize = u * 3.6f; text.color = Ui.TEXT
            c.drawText(fit(t ?: "Nic nehraje", text, tw), tx, ay + u * 4.2f, text)
            dim.textSize = u * 3.2f
            c.drawText(fit(if (t != null) m.artist ?: "" else "Klepni a vyber hudbu", dim, tw), tx, ay + u * 8.6f, dim)

            // tlačítka předchozí / hrát–pauza / další
            val br = minOf(u * 4.6f, (r.bottom - tmp.bottom - pad) / 2.4f)
            val cy = r.bottom - pad - br
            val cx = r.centerX()
            val gap = br * 2.7f
            prevR.set(cx - gap - br, cy - br, cx - gap + br, cy + br)
            playR.set(cx - br, cy - br, cx + br, cy + br)
            nextR.set(cx + gap - br, cy - br, cx + gap + br, cy + br)
            fill.color = Ui.CARD_HI
            c.drawCircle(prevR.centerX(), cy, br, fill)
            c.drawCircle(nextR.centerX(), cy, br, fill)
            fill.color = Ui.TEXT
            c.drawCircle(cx, cy, br, fill)
            val s = br * 0.42f
            fill.color = Ui.TEXT
            skip(c, prevR.centerX(), cy, s, -1)
            skip(c, nextR.centerX(), cy, s, 1)
            fill.color = Ui.BG
            if (m.isPlaying) {
                c.drawRect(cx - s * 0.75f, cy - s, cx - s * 0.25f, cy + s, fill)
                c.drawRect(cx + s * 0.25f, cy - s, cx + s * 0.75f, cy + s, fill)
            } else {
                path.reset()
                path.moveTo(cx - s * 0.6f, cy - s); path.lineTo(cx + s * 0.9f, cy); path.lineTo(cx - s * 0.6f, cy + s); path.close()
                c.drawPath(path, fill)
            }
        }

        /** Šipka „další“ (dir = 1) nebo „předchozí“ (dir = −1): trojúhelník a čárka. */
        private fun skip(c: Canvas, cx: Float, cy: Float, s: Float, dir: Int) {
            path.reset()
            path.moveTo(cx - dir * s * 0.7f, cy - s); path.lineTo(cx + dir * s * 0.5f, cy); path.lineTo(cx - dir * s * 0.7f, cy + s); path.close()
            c.drawPath(path, fill)
            val bx = cx + dir * s * 0.55f
            c.drawRect(minOf(bx, bx + dir * s * 0.28f), cy - s, maxOf(bx, bx + dir * s * 0.28f), cy + s, fill)
        }

        private fun drawNote(c: Canvas, cx: Float, cy: Float, r: Float) {
            fill.color = Ui.PRIMARY
            c.drawOval(RectF(cx - r * 0.9f, cy + r * 0.3f, cx + r * 0.1f, cy + r * 1.0f), fill)
            c.drawRect(cx - r * 0.05f, cy - r, cx + r * 0.12f, cy + r * 0.65f, fill)
            c.drawRect(cx - r * 0.05f, cy - r, cx + r * 0.7f, cy - r * 0.75f, fill)
        }

        private var downX = 0f
        private var downY = 0f

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.x - downX) > u * 4 || abs(e.y - downY) > u * 4) return true
                    val x = e.x; val y = e.y
                    fun hit(r: RectF, pad: Float = 0f) = x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad
                    val m = app.media
                    when {
                        hit(prevR, u) -> m.command("previous")
                        hit(playR, u) -> m.command("toggle")
                        hit(nextR, u) -> m.command("next")
                        hit(musicR) -> app.showPage("music")
                        hit(weatherR) || hit(graphR) -> app.showPage("forecast")
                        hit(calR) -> app.showPage("calendar")
                        hit(heatR) || hit(airR) -> app.showPage("home")
                    }
                }
            }
            return true
        }
    }
}
