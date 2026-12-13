package com.expressive.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ============================================================================
// СЕЗОННЫЕ ЭФФЕКТЫ: по эффекту на каждый месяц плюс праздники Шри-Ланки.
// Всё рисуется кодом, без картинок. Лёгкие: несколько десятков частиц, ~30 кадров в секунду,
// только пока клавиатура на экране, выключаются вместе с энергосбережением (KeyboardSettings.forPower).
// Касания не перехватывают. Каждый эффект можно отключить, в том числе для автоматического режима.
// ============================================================================

/**
 * ru — название (ключ перевода), whenRu — когда показывается в автоматическом режиме.
 * Имена CHRISTMAS, AVURUDU, VESAK, MONSOON сохранены: они уже лежат в настройках пользователей.
 */
enum class Season(val ru: String, val whenRu: String) {
    NEW_YEAR("Новый год: фейерверк", "31 декабря и 1 января"),
    INDEPENDENCE("День независимости: конфетти цветов флага", "3–5 февраля"),
    AVURUDU_FOOD("Авурудху: кокис, кавум, кирибат", "10–16 апреля"),
    DEEPAVALI("Дипавали: светильники и искры", "Дипавали, по луне"),
    EID("Рамазан и Хадж: полумесяц и звёзды", "Ид аль-Фитр и Ид аль-Адха"),
    POYA("Поя: полная луна и цветы арали", "Дни полнолуния (Поя)"),
    PONGAL("Тай Понгал: рассвет и бархатцы", "Январь"),
    HEARTS("Сердечки", "Февраль"),
    NIL_MANEL("Нил манель: синие кувшинки", "Март"),
    AVURUDU("Авурудху: лепестки эрабаду", "Апрель"),
    VESAK("Весак: фонари куду и гирлянды", "Май"),
    MONSOON("Муссон: дождь", "Июнь и ноябрь"),
    PERAHERA("Эсала Перахера: шествие слонов", "Июль"),
    KITES("Воздушные змеи", "Август"),
    FIREFLIES("Светлячки", "Сентябрь"),
    BUBBLES("Мыльные пузыри: День детей", "Октябрь"),
    CHRISTMAS("Рождество: снежинки", "Декабрь");
}

object Seasons {
    private fun dateOf(cal: Calendar): LocalDate =
        LocalDate.of(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    /** Эффект месяца: на каждый месяц свой. */
    fun forMonth(month: Int): Season = when (month) {
        1 -> Season.PONGAL
        2 -> Season.HEARTS
        3 -> Season.NIL_MANEL
        4 -> Season.AVURUDU
        5 -> Season.VESAK
        6 -> Season.MONSOON
        7 -> Season.PERAHERA
        8 -> Season.KITES
        9 -> Season.FIREFLIES
        10 -> Season.BUBBLES
        11 -> Season.MONSOON
        else -> Season.CHRISTMAS
    }

    /** Все эффекты, подходящие к дате, по убыванию важности: сначала праздники, последним — эффект месяца. */
    fun candidates(date: LocalDate): List<Season> {
        val m = date.monthValue
        val d = date.dayOfMonth
        val out = ArrayList<Season>(4)
        if ((m == 12 && d == 31) || (m == 1 && d == 1)) out += Season.NEW_YEAR
        if (m == 2 && d in 3..5) out += Season.INDEPENDENCE
        if (m == 4 && d in 10..16) out += Season.AVURUDU_FOOD
        if (Moon.isDeepavali(date)) out += Season.DEEPAVALI
        if (isEid(date)) out += Season.EID
        // в мае Поя — это Весак, у него свой эффект
        if (m != 5 && Moon.isPoya(date)) out += Season.POYA
        out += forMonth(m)
        return out
    }

    /** Эффект для даты с учётом отключённых пользователем; null — все подходящие выключены. */
    fun forDate(date: LocalDate, off: Set<String> = emptySet()): Season? =
        candidates(date).firstOrNull { it.name !in off }

    fun forDate(cal: Calendar = Calendar.getInstance(), off: Set<String> = emptySet()): Season? = forDate(dateOf(cal), off)

    /** mode: AUTO или имя эффекта. Выбранный вручную эффект показывается всегда. */
    fun resolve(mode: String, cal: Calendar = Calendar.getInstance(), off: Set<String> = emptySet()): Season? =
        if (mode == "AUTO") forDate(cal, off) else Season.entries.firstOrNull { it.name == mode }

    /** Ид аль-Фитр (1 шавваля) и Ид аль-Адха (10 зу-ль-хиджа) по календарю Умм аль-Кура, с запасом в пару дней. */
    fun isEid(date: LocalDate): Boolean = try {
        val h = HijrahDate.from(date)
        val month = h.get(ChronoField.MONTH_OF_YEAR)
        val day = h.get(ChronoField.DAY_OF_MONTH)
        (month == 10 && day in 1..3) || (month == 12 && day in 10..12)
    } catch (_: Exception) {
        false
    }

    fun count(season: Season, density: String): Int {
        val base = when (density) {
            "LOW" -> 18
            "HIGH" -> 60
            else -> 36
        }
        val n = when (season) {
            Season.MONSOON -> base * 3 / 2
            Season.NEW_YEAR -> base / 6
            Season.KITES -> base / 9
            Season.VESAK -> max(3, base / 9)
            Season.PERAHERA -> max(2, base / 12)
            Season.FIREFLIES, Season.DEEPAVALI, Season.EID -> base * 6 / 10
            Season.PONGAL, Season.POYA, Season.NIL_MANEL, Season.AVURUDU_FOOD, Season.HEARTS, Season.BUBBLES -> base * 4 / 10
            else -> base
        }
        return max(2, n)
    }
}

/**
 * Фазы Луны по Миусу («Астрономические алгоритмы», гл. 49), точность — минуты.
 * Даты считаются по времени Шри-Ланки (UTC+5:30): по ним выпадают Поя и Дипавали.
 */
object Moon {
    private val LK = ZoneOffset.ofHoursMinutes(5, 30)
    private fun rad(deg: Double) = Math.toRadians(deg % 360.0)

    /** Момент фазы, мс от эпохи. k — целое для новолуния, k + 0.5 — для полнолуния. */
    fun phaseMillis(k: Double): Long {
        val full = abs(k - floor(k) - 0.5) < 0.01
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        var jde = 2451550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.000000150 * t3 + 0.00000000073 * t4
        val e = 1 - 0.002516 * t - 0.0000074 * t2
        val m = rad(2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3)
        val mp = rad(201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4)
        val f = rad(160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4)
        val om = rad(124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3)
        jde += (if (full) -0.40614 else -0.40720) * sin(mp) +
            (if (full) 0.17302 else 0.17241) * e * sin(m) +
            (if (full) 0.01614 else 0.01608) * sin(2 * mp) +
            (if (full) 0.01043 else 0.01039) * sin(2 * f) +
            (if (full) 0.00734 else 0.00739) * e * sin(mp - m) -
            (if (full) 0.00515 else 0.00514) * e * sin(mp + m) +
            (if (full) 0.00209 else 0.00208) * e * e * sin(2 * m) -
            0.00111 * sin(mp - 2 * f) -
            0.00057 * sin(mp + 2 * f) +
            0.00056 * e * sin(2 * mp + m) -
            0.00042 * sin(3 * mp) +
            0.00042 * e * sin(m + 2 * f) +
            0.00038 * e * sin(m - 2 * f) -
            0.00024 * e * sin(2 * mp - m) -
            0.00017 * sin(om)
        return ((jde - 2440587.5) * 86_400_000.0).toLong()
    }

    private fun lkDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atOffset(LK).toLocalDate()

    private fun phasesAround(date: LocalDate, full: Boolean): List<LocalDate> {
        val years = date.year + (date.dayOfYear - 1) / 365.25 - 2000.0
        val k0 = floor(years * 12.3685)
        return (-1..1).map { lkDate(phaseMillis(k0 + it + if (full) 0.5 else 0.0)) }
    }

    fun fullMoonsAround(date: LocalDate) = phasesAround(date, full = true)
    fun newMoonsAround(date: LocalDate) = phasesAround(date, full = false)

    /** Поя — день полнолуния или день перед ним (по лунному дню, титхи, праздник часто выпадает накануне). */
    fun isPoya(date: LocalDate): Boolean =
        fullMoonsAround(date).any { date == it || date == it.minusDays(1) }

    /** Дипавали — новолуние между серединой октября и серединой ноября; праздник обычно накануне. */
    fun isDeepavali(date: LocalDate): Boolean {
        val from = LocalDate.of(date.year, 10, 14)
        val to = LocalDate.of(date.year, 11, 15)
        return newMoonsAround(date).any { nm ->
            !nm.isBefore(from) && !nm.isAfter(to) && !date.isBefore(nm.minusDays(2)) && !date.isAfter(nm)
        }
    }
}

/** Частицы в dp относительно слоя клавиатуры. */
private class SeasonField(val season: Season, val n: Int) {
    val x = FloatArray(n)
    val y = FloatArray(n)
    val speed = FloatArray(n)
    val dim = FloatArray(n)
    val phase = FloatArray(n)
    val tint = IntArray(n)
    /** Снег: сколько ещё лежать на клавише. Фейерверк: время с начала залпа. Змеи: высота полёта. */
    val rest = FloatArray(n)
    /** Бабочки и светлячки: направление полёта. Фейерверк: задержка перед запуском. */
    val heading = FloatArray(n)
    private val rnd = java.util.Random()
    private val path = Path()
    private var w = 0f
    private var h = 0f
    private var keys: List<Rect> = emptyList()
    private var keysAt = 0L
    var time = 0f
        private set

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 0f
        w = width
        h = height
        if (first) for (i in 0 until n) spawn(i, anywhere = true)
    }

    private fun r() = rnd.nextFloat()

    private fun spawn(i: Int, anywhere: Boolean) {
        x[i] = r() * w
        phase[i] = r() * 2f * PI.toFloat()
        rest[i] = 0f
        heading[i] = r() * 2f * PI.toFloat()
        when (season) {
            Season.CHRISTMAS -> {
                dim[i] = 2.8f + r() * 2.6f
                speed[i] = 16f + r() * 24f + dim[i] * 3f
            }
            Season.AVURUDU -> {
                dim[i] = 3f + r() * 2.5f
                speed[i] = 16f + r() * 18f
                tint[i] = rnd.nextInt(PETALS.size)
            }
            Season.AVURUDU_FOOD -> {
                dim[i] = 6f + r() * 3f
                speed[i] = 22f + r() * 22f
                tint[i] = rnd.nextInt(5) // 0,1 — кокис, 2 — кавум, 3 — кирибат, 4 — банан
            }
            Season.VESAK -> {
                // фонари висят на нитях у верхнего края и покачиваются
                dim[i] = 9f + r() * 4f
                x[i] = w * (i + 0.5f) / n + (r() - 0.5f) * w / n * 0.4f
                y[i] = 26f + r() * 46f // длина нити
                tint[i] = rnd.nextInt(LANTERNS.size)
                return
            }
            Season.MONSOON -> {
                dim[i] = 9f + r() * 8f
                speed[i] = 260f + r() * 180f
            }
            Season.NEW_YEAR -> {
                x[i] = w * (0.12f + r() * 0.76f)
                y[i] = h * (0.12f + r() * 0.35f) // высота разрыва
                dim[i] = 28f + r() * 34f // радиус разлёта
                tint[i] = rnd.nextInt(FIREWORKS.size)
                heading[i] = if (anywhere) r() * 2.5f else 0.2f + r() * 1.4f // пауза перед запуском
                return
            }
            Season.INDEPENDENCE -> {
                dim[i] = 3.5f + r() * 2.5f
                speed[i] = 22f + r() * 26f
                tint[i] = rnd.nextInt(FLAG.size)
            }
            Season.PONGAL -> {
                dim[i] = 4f + r() * 3f
                speed[i] = 14f + r() * 16f
                tint[i] = rnd.nextInt(MARIGOLD.size)
            }
            Season.POYA -> {
                dim[i] = 4.5f + r() * 2.5f
                speed[i] = 12f + r() * 14f
            }
            Season.HEARTS -> {
                dim[i] = 4f + r() * 4f
                speed[i] = 14f + r() * 16f
                tint[i] = rnd.nextInt(HEARTS.size)
            }
            Season.BUBBLES -> {
                dim[i] = 5f + r() * 9f
                speed[i] = 12f + r() * 16f
                tint[i] = rnd.nextInt(BUBBLES.size)
            }
            Season.PERAHERA -> {
                // слоны идут цепочкой по нижнему краю слева направо
                dim[i] = 12f
                tint[i] = rnd.nextInt(CAPARISON.size)
                x[i] = if (anywhere) w * i / n else -dim[i] * 2.5f - r() * dim[i] * 2f
                y[i] = h
                return
            }
            Season.DEEPAVALI -> {
                tint[i] = if (rnd.nextInt(10) < 3) 0 else 1 // 0 — светильник дия, 1 — искра
                dim[i] = if (tint[i] == 0) 6f + r() * 2.5f else 2.5f + r() * 3f
                speed[i] = 8f + r() * 12f
            }
            Season.NIL_MANEL -> {
                dim[i] = 5f + r() * 2.5f
                speed[i] = 12f + r() * 14f
                tint[i] = rnd.nextInt(LILY.size)
            }
            Season.FIREFLIES -> {
                dim[i] = 1.2f + r() * 1.2f
                speed[i] = 6f + r() * 9f
            }
            Season.KITES -> {
                dim[i] = 9f + r() * 5f
                speed[i] = 9f + r() * 9f
                tint[i] = rnd.nextInt(KITES.size)
                rest[i] = h * (0.15f + r() * 0.5f)
            }
            Season.EID -> {
                dim[i] = 1.5f + r() * 2.5f
                speed[i] = 1.2f + r() * 2f // скорость мерцания
                y[i] = r() * h * 0.9f
                x[i] = r() * w * 0.75f
                return
            }
        }
        y[i] = when {
            anywhere -> r() * h
            season.rises() -> h + dim[i] * 2f
            season == Season.KITES -> rest[i]
            season == Season.FIREFLIES -> r() * h
            else -> -dim[i] * 2f - r() * 20f
        }
        if (!anywhere && season == Season.KITES) x[i] = -dim[i] * 2f
    }

    private fun Season.rises() = this == Season.HEARTS || this == Season.BUBBLES || this == Season.DEEPAVALI

    fun step(dt: Float) {
        if (w <= 0f || h <= 0f) return
        time += dt
        if (season == Season.CHRISTMAS) refreshKeys()
        for (i in 0 until n) {
            when (season) {
                Season.MONSOON -> {
                    y[i] += speed[i] * dt
                    x[i] += speed[i] * 0.18f * dt
                    if (y[i] > h + dim[i]) spawn(i, anywhere = false)
                    if (x[i] > w) x[i] -= w
                }
                Season.CHRISTMAS -> {
                    if (rest[i] > 0f) {
                        rest[i] -= dt
                        if (rest[i] <= 0f) spawn(i, anywhere = false)
                        continue
                    }
                    val before = y[i]
                    y[i] += speed[i] * dt
                    x[i] += sin(time * 0.9f + phase[i]) * 10f * dt
                    if (y[i] > h + dim[i]) {
                        spawn(i, anywhere = false)
                    } else if (rnd.nextInt(4) == 0) {
                        // часть снежинок ложится на верх клавиши и тает через пару секунд
                        for (k in keys) {
                            if (x[i] > k.left + 3f && x[i] < k.right - 3f && before < k.top && y[i] >= k.top) {
                                y[i] = k.top - dim[i] * 0.6f
                                rest[i] = 2f + r() * 2.5f
                                break
                            }
                        }
                    }
                }
                Season.NEW_YEAR -> {
                    rest[i] += dt
                    if (rest[i] > heading[i] + LAUNCH + BURST) spawn(i, anywhere = false)
                }
                Season.EID -> {
                    // звёзды стоят на месте и мерцают; погасшая звезда загорается в другом месте
                    val a = sin(time * speed[i] + phase[i])
                    if (a < -0.98f && rest[i] == 0f) {
                        rest[i] = 1f
                        x[i] = r() * w * 0.75f
                        y[i] = r() * h * 0.9f
                    } else if (a > 0f) rest[i] = 0f
                }
                Season.VESAK -> Unit // качание считается при рисовании
                Season.PERAHERA -> {
                    x[i] += ELEPHANT_SPEED * dt
                    y[i] = h
                    if (x[i] > w + dim[i] * 2.5f) {
                        // встаём в хвост шествия, не наезжая на последнего слона
                        var tailX = 0f
                        for (j in 0 until n) if (j != i) tailX = min(tailX, x[j])
                        spawn(i, anywhere = false)
                        x[i] = min(x[i], tailX - dim[i] * 4.2f)
                    }
                }
                Season.FIREFLIES -> {
                    heading[i] += (r() - 0.5f) * 5f * dt
                    // у края разворачиваемся к середине
                    if (x[i] < 0f || x[i] > w || y[i] < 0f || y[i] > h) {
                        heading[i] = atan2(h / 2f - y[i], w / 2f - x[i]) + (r() - 0.5f)
                    }
                    x[i] += cos(heading[i]) * speed[i] * dt
                    y[i] += sin(heading[i]) * speed[i] * dt
                }
                Season.KITES -> {
                    x[i] += speed[i] * dt
                    y[i] = rest[i] + sin(time * 0.8f + phase[i]) * 8f
                    if (x[i] > w + dim[i] * 2f) spawn(i, anywhere = false)
                }
                else -> if (season.rises()) {
                    y[i] -= speed[i] * dt
                    x[i] += sin(time * 0.8f + phase[i]) * 6f * dt
                    if (y[i] < -dim[i] * 4f) spawn(i, anywhere = false)
                } else {
                    // падающие: лепестки, еда, конфетти, бархатцы, цветы арали
                    y[i] += speed[i] * dt
                    val sway = if (season == Season.AVURUDU_FOOD) 8f else 20f
                    x[i] += (sin(time * 1.3f + phase[i]) * sway + 5f) * dt
                    if (y[i] > h + dim[i] * 3f || x[i] > w + 12f) spawn(i, anywhere = false)
                }
            }
        }
    }

    private fun refreshKeys() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - keysAt < 600L) return
        keysAt = now
        keys = KeyboardGeometry.visible().mapNotNull { (h, r) -> if (h.key.type == KeyType.SPACER) null else r }
    }

    fun DrawScope.render() {
        val d = density
        when (season) {
            Season.PONGAL -> sun(d)
            Season.POYA -> fullMoon(d)
            Season.EID -> crescent(d)
            Season.VESAK -> lightStrings(d)
            else -> Unit
        }
        for (i in 0 until n) {
            val c = Offset(x[i] * d, y[i] * d)
            val s = dim[i] * d
            val spin = (time * 50f + phase[i] * 57f) % 360f
            when (season) {
                Season.CHRISTMAS -> {
                    val a = if (rest[i] > 0f) rest[i].coerceIn(0f, 1f) * 0.9f else 0.85f
                    snowflake(c, s, spin * 0.4f, Color.White.copy(alpha = a), d)
                }
                Season.AVURUDU -> rotate(spin * 1.2f, c) {
                    drawOval(PETALS[tint[i]], Offset(c.x - s * 0.5f, c.y - s), Size(s, s * 2f))
                }
                Season.AVURUDU_FOOD -> food(c, s, tint[i], spin * 0.5f)
                Season.VESAK -> kudu(i, d)
                Season.MONSOON -> drawLine(
                    RAIN, c, Offset(c.x - s * 0.18f, c.y - s),
                    strokeWidth = 1.1f * d, cap = StrokeCap.Round
                )
                Season.NEW_YEAR -> firework(i, d)
                Season.INDEPENDENCE -> rotate(spin * 2f, c) {
                    val flip = abs(cos(time * 5f + phase[i]))
                    drawRect(FLAG[tint[i]], Offset(c.x - s * flip / 2f, c.y - s * 0.3f), Size(s * flip + d * 0.5f, s * 0.6f))
                }
                Season.PONGAL -> marigold(c, s, MARIGOLD[tint[i]], spin)
                Season.POYA -> araliya(c, s, spin)
                Season.HEARTS -> {
                    val a = (y[i] / h).coerceIn(0f, 1f) * 0.9f
                    heart(c, s, HEARTS[tint[i]].copy(alpha = a))
                }
                Season.BUBBLES -> {
                    val wob = 1f + 0.06f * sin(time * 4f + phase[i])
                    drawCircle(BUBBLES[tint[i]].copy(alpha = 0.12f), s, c)
                    drawCircle(Color.White.copy(alpha = 0.55f), s * wob, c, style = Stroke(0.9f * d))
                    drawCircle(Color.White.copy(alpha = 0.7f), s * 0.18f, Offset(c.x - s * 0.4f, c.y - s * 0.4f))
                }
                Season.PERAHERA -> elephant(c, s, i, d)
                Season.DEEPAVALI -> if (tint[i] == 0) diya(c, s, i) else sparkle(c, s * twinkle(i), GOLD, d)
                Season.NIL_MANEL -> nilManel(c, s, LILY[tint[i]], spin)
                Season.FIREFLIES -> {
                    val b = sin(time * 1.8f + phase[i]).coerceAtLeast(0f)
                    val a = b * b
                    if (a > 0.02f) {
                        drawCircle(
                            Brush.radialGradient(listOf(FIREFLY.copy(alpha = 0.55f * a), FIREFLY.copy(alpha = 0f)), c, s * 5f),
                            s * 5f, c
                        )
                        drawCircle(FIREFLY.copy(alpha = a), s, c)
                    }
                }
                Season.KITES -> kite(c, s, KITES[tint[i]], i, d)
                Season.EID -> sparkle(c, s * 1.8f * twinkle(i), STAR, d)
            }
        }
    }

    private fun twinkle(i: Int) = 0.35f + 0.65f * abs(sin(time * speed[i].coerceAtMost(3f) + phase[i]))

    // ---------------------------------------------------------------- рисунки

    private fun DrawScope.snowflake(c: Offset, r: Float, angle: Float, col: Color, d: Float) {
        val stroke = 0.8f * d
        for (j in 0 until 6) {
            val t = Math.toRadians((angle + j * 60f).toDouble())
            val dx = cos(t).toFloat()
            val dy = sin(t).toFloat()
            drawLine(col, c, Offset(c.x + dx * r, c.y + dy * r), stroke, StrokeCap.Round)
            val bx = c.x + dx * r * 0.55f
            val by = c.y + dy * r * 0.55f
            for (side in intArrayOf(-1, 1)) {
                val tb = t + side * PI / 4
                drawLine(
                    col, Offset(bx, by),
                    Offset(bx + cos(tb).toFloat() * r * 0.32f, by + sin(tb).toFloat() * r * 0.32f),
                    stroke, StrokeCap.Round
                )
            }
        }
    }

    /**
     * Весак куду: восьмиконечный фонарь-звезда (два наложенных квадрата) на нити от верхнего края,
     * со светом внутри, рамкой из реек и бумажными хвостами снизу. Качается как маятник.
     */
    private fun DrawScope.kudu(i: Int, d: Float) {
        val s = dim[i] * d
        val anchor = Offset(x[i] * d, 0f)
        val c = Offset(anchor.x, y[i] * d)
        val col = LANTERNS[tint[i]]
        val flicker = 0.8f + 0.2f * sin(time * 3f + phase[i] * 4f)
        rotate(sin(time * 0.9f + phase[i]) * 7f, anchor) {
            drawLine(KUDU_FRAME, anchor, Offset(c.x, c.y - s * 1.2f), 0.8f * d)
            drawCircle(
                Brush.radialGradient(listOf(WARM.copy(alpha = 0.5f * flicker), WARM.copy(alpha = 0f)), c, s * 2.4f),
                s * 2.4f, c
            )
            // хвосты: три бумажные ленты снизу
            val tails = floatArrayOf(-0.6f, 0f, 0.6f)
            for ((k, tx) in tails.withIndex()) {
                val tcol = KUDU_TAILS[(tint[i] + k) % KUDU_TAILS.size]
                var prev = Offset(c.x + tx * s, c.y + s * 0.9f)
                for (j in 1..5) {
                    val p = Offset(
                        prev.x + tx * s * 0.08f + sin(time * 2.4f + phase[i] + j * 0.8f + k) * s * 0.12f,
                        prev.y + s * 0.46f
                    )
                    drawLine(tcol, prev, p, s * 0.14f, StrokeCap.Round)
                    prev = p
                }
            }
            // восьмиконечная звезда
            polygon(c, 16, s * 1.2f, s * 0.72f, -90f)
            drawPath(path, col.copy(alpha = 0.92f))
            drawPath(path, KUDU_FRAME, style = Stroke(1f * d))
            // светлое восьмиугольное окно с рейками каркаса
            polygon(c, 8, s * 0.62f, s * 0.62f, -67.5f)
            drawPath(path, Color.White.copy(alpha = 0.85f * flicker))
            drawPath(path, KUDU_FRAME, style = Stroke(0.8f * d))
            for (j in 0 until 8) {
                val t = Math.toRadians(-90.0 + j * 45.0)
                drawLine(
                    KUDU_FRAME.copy(alpha = 0.6f), c,
                    Offset(c.x + cos(t).toFloat() * s * 1.2f, c.y + sin(t).toFloat() * s * 1.2f), 0.5f * d
                )
            }
            drawCircle(WARM, s * 0.22f, c)
            // крышечка сверху
            drawCircle(KUDU_FRAME, s * 0.12f, Offset(c.x, c.y - s * 1.2f))
        }
    }

    /** Гирлянды Весака: две провисающие нити лампочек вдоль верхнего края, огоньки бегут по кругу. */
    private fun DrawScope.lightStrings(d: Float) {
        val wpx = size.width
        val step = 20f * d
        for (row in 0 until 2) {
            val y0 = if (row == 0) 3f * d else -4f * d
            val sag = if (row == 0) 16f * d else 30f * d
            fun at(t: Float) = Offset(t * wpx, y0 + sag * 4f * t * (1f - t))
            var prev = at(0f)
            for (j in 1..16) {
                val p = at(j / 16f)
                drawLine(WIRE, prev, p, 0.7f * d)
                prev = p
            }
            val bulbs = (wpx / step).toInt()
            val chase = (time * 3f).toInt()
            for (j in 0..bulbs) {
                val p = at(j / bulbs.toFloat())
                val col = BULBS[(j + row) % BULBS.size]
                val on = (j + chase + row) % 3 != 0
                val a = if (on) 1f else 0.3f
                if (on) drawCircle(col.copy(alpha = 0.35f), 4.5f * d, p)
                drawCircle(col.copy(alpha = a), 1.8f * d, p)
            }
        }
    }

    /** Многоугольник или звезда: n вершин, чётные на радиусе outer, нечётные на inner. */
    private fun polygon(c: Offset, n: Int, outer: Float, inner: Float, startDeg: Float) {
        path.reset()
        for (j in 0 until n) {
            val t = Math.toRadians((startDeg + j * 360f / n).toDouble())
            val r = if (j % 2 == 0) outer else inner
            val px = c.x + cos(t).toFloat() * r
            val py = c.y + sin(t).toFloat() * r
            if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
    }

    private fun diamond(c: Offset, hw: Float, hh: Float) {
        path.reset()
        path.moveTo(c.x, c.y - hh)
        path.lineTo(c.x + hw, c.y)
        path.lineTo(c.x, c.y + hh)
        path.lineTo(c.x - hw, c.y)
        path.close()
    }

    private fun DrawScope.firework(i: Int, d: Float) {
        val t = rest[i] - heading[i]
        if (t < 0f) return
        val top = Offset(x[i] * d, y[i] * d)
        val col = FIREWORKS[tint[i]]
        if (t < LAUNCH) {
            // ракета поднимается снизу
            val k = t / LAUNCH
            val e = 1f - (1f - k) * (1f - k)
            val p = Offset(top.x, (h * d) + (top.y - h * d) * e)
            drawLine(col.copy(alpha = 0.35f), p, Offset(p.x, p.y + 10f * d), 1.4f * d, StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = 0.9f), 1.5f * d, p)
            return
        }
        val tb = t - LAUNCH
        val k = (tb / BURST).coerceIn(0f, 1f)
        val reach = dim[i] * d * (1f - (1f - k) * (1f - k) * (1f - k))
        val droop = 16f * d * tb * tb
        val a = 1f - k
        if (tb < 0.15f) drawCircle(Color.White.copy(alpha = 0.6f * (1f - tb / 0.15f)), dim[i] * d * 0.35f, top)
        for (j in 0 until SPARKS) {
            val ang = (j * 2.0 * PI / SPARKS + phase[i]).toFloat()
            val dx = cos(ang)
            val dy = sin(ang)
            val end = Offset(top.x + dx * reach, top.y + dy * reach + droop)
            val start = Offset(top.x + dx * reach * 0.7f, top.y + dy * reach * 0.7f + droop * 0.8f)
            drawLine(col.copy(alpha = a * 0.7f), start, end, 1.3f * d, StrokeCap.Round)
            drawCircle(col.copy(alpha = a), 1.5f * d, end)
        }
    }

    /** Кокис (кружевной цветок из теста), кавум, кирибат, банан. */
    private fun DrawScope.food(c: Offset, s: Float, kind: Int, angle: Float) {
        when (kind) {
            0, 1 -> {
                val ring = Stroke(s * 0.2f)
                drawCircle(KOKIS, s, c, style = ring)
                for (j in 0 until 6) {
                    val t = Math.toRadians((angle + j * 60f).toDouble())
                    val p = Offset(c.x + cos(t).toFloat() * s * 0.58f, c.y + sin(t).toFloat() * s * 0.58f)
                    drawCircle(KOKIS, s * 0.3f, p, style = Stroke(s * 0.14f))
                }
                drawCircle(KOKIS_DARK, s * 0.2f, c)
            }
            2 -> {
                drawOval(KAVUM, Offset(c.x - s, c.y - s * 0.7f), Size(s * 2f, s * 1.4f))
                drawOval(KAVUM_LIGHT, Offset(c.x - s * 0.6f, c.y - s * 0.45f), Size(s * 1.1f, s * 0.6f))
                drawCircle(KAVUM_DARK, s * 0.32f, Offset(c.x, c.y - s * 0.75f))
            }
            3 -> rotate(angle * 0.3f, c) {
                diamond(c, s * 1.1f, s * 0.8f)
                drawPath(path, KIRIBATH)
                drawPath(path, KIRIBATH_EDGE, style = Stroke(s * 0.1f))
            }
            else -> rotate(angle, c) {
                drawArc(
                    BANANA, 200f, 140f, false, Offset(c.x - s, c.y - s * 0.6f), Size(s * 2f, s * 2f),
                    style = Stroke(s * 0.5f, cap = StrokeCap.Round)
                )
            }
        }
    }

    private fun DrawScope.marigold(c: Offset, s: Float, col: Color, angle: Float) {
        for (j in 0 until 8) {
            val t = Math.toRadians((angle + j * 45f).toDouble())
            drawCircle(col, s * 0.42f, Offset(c.x + cos(t).toFloat() * s * 0.55f, c.y + sin(t).toFloat() * s * 0.55f))
        }
        drawCircle(MARIGOLD_CORE, s * 0.42f, c)
    }

    /** Арали (франжипани): пять белых лепестков и жёлтая серединка — цветы для подношения в Поя. */
    private fun DrawScope.araliya(c: Offset, s: Float, angle: Float) {
        for (j in 0 until 5) rotate(angle + j * 72f, c) {
            drawOval(ARALIYA, Offset(c.x - s * 0.3f, c.y - s * 1.05f), Size(s * 0.6f, s * 1.05f))
        }
        drawCircle(ARALIYA_CORE, s * 0.3f, c)
    }

    private fun DrawScope.heart(c: Offset, s: Float, col: Color) {
        path.reset()
        path.moveTo(c.x, c.y + s)
        path.cubicTo(c.x - s * 1.6f, c.y - s * 0.2f, c.x - s * 0.6f, c.y - s * 1.3f, c.x, c.y - s * 0.45f)
        path.cubicTo(c.x + s * 0.6f, c.y - s * 1.3f, c.x + s * 1.6f, c.y - s * 0.2f, c.x, c.y + s)
        path.close()
        drawPath(path, col)
    }

    private fun DrawScope.sparkle(c: Offset, s: Float, col: Color, d: Float) {
        drawLine(col, Offset(c.x - s, c.y), Offset(c.x + s, c.y), 1f * d, StrokeCap.Round)
        drawLine(col, Offset(c.x, c.y - s), Offset(c.x, c.y + s), 1f * d, StrokeCap.Round)
        drawCircle(col, 0.9f * d, c)
    }

    /** Дия: глиняная чаша с трепещущим огоньком. */
    private fun DrawScope.diya(c: Offset, s: Float, i: Int) {
        val flick = 0.8f + 0.2f * sin(time * 11f + phase[i] * 3f)
        val flame = Offset(c.x + s * 0.45f, c.y - s * 0.45f)
        drawCircle(
            Brush.radialGradient(listOf(FLAME.copy(alpha = 0.5f * flick), FLAME.copy(alpha = 0f)), flame, s * 2f),
            s * 2f, flame
        )
        drawArc(DIYA, 0f, 180f, true, Offset(c.x - s, c.y - s * 0.55f), Size(s * 2f, s * 1.1f))
        drawLine(DIYA_RIM, Offset(c.x - s, c.y), Offset(c.x + s, c.y), s * 0.16f, StrokeCap.Round)
        val fh = s * 0.95f * flick
        drawOval(FLAME, Offset(flame.x - s * 0.2f, flame.y - fh * 0.6f), Size(s * 0.4f, fh))
        drawOval(Color.White.copy(alpha = 0.85f), Offset(flame.x - s * 0.08f, flame.y - fh * 0.2f), Size(s * 0.16f, fh * 0.45f))
    }

    /** Нил манель (голубая кувшинка, национальный цветок): острые сине-лиловые лепестки в два ряда. */
    private fun DrawScope.nilManel(c: Offset, s: Float, col: Color, angle: Float) {
        for (j in 0 until 8) rotate(angle + j * 45f, c) {
            drawOval(col, Offset(c.x - s * 0.22f, c.y - s * 1.15f), Size(s * 0.44f, s * 1.15f))
        }
        val inner = col.copy(red = min(1f, col.red + 0.2f), green = min(1f, col.green + 0.2f), blue = min(1f, col.blue + 0.1f))
        for (j in 0 until 6) rotate(angle + 22f + j * 60f, c) {
            drawOval(inner, Offset(c.x - s * 0.16f, c.y - s * 0.7f), Size(s * 0.32f, s * 0.7f))
        }
        drawCircle(LILY_CORE, s * 0.24f, c)
    }

    /**
     * Слон Перахеры, смотрит вправо, c — точка на земле. Тёмный силуэт в праздничной попоне
     * с мигающими огоньками по краю, ноги шагают, хобот покачивается.
     */
    private fun DrawScope.elephant(c: Offset, s: Float, i: Int, d: Float) {
        val walk = time * 5f + phase[i]
        val legW = s * 0.32f
        val legTop = c.y - s * 0.85f
        val legXs = floatArrayOf(-0.95f, -0.55f, 0.3f, 0.68f)
        for ((k, lx) in legXs.withIndex()) {
            val swing = sin(walk + if (k % 2 == 0) 0f else PI.toFloat()) * s * 0.1f
            drawRoundRect(
                ELEPHANT, Offset(c.x + lx * s + swing, legTop), Size(legW, c.y - legTop),
                androidx.compose.ui.geometry.CornerRadius(legW * 0.3f)
            )
        }
        // хвост
        drawLine(ELEPHANT, Offset(c.x - s * 1.15f, c.y - s * 1.5f), Offset(c.x - s * 1.3f + sin(walk) * s * 0.08f, c.y - s * 0.8f), s * 0.08f, StrokeCap.Round)
        // тело и голова
        drawOval(ELEPHANT, Offset(c.x - s * 1.25f, c.y - s * 2f), Size(s * 2.2f, s * 1.35f))
        val head = Offset(c.x + s * 1.05f, c.y - s * 1.65f)
        drawCircle(ELEPHANT, s * 0.58f, head)
        // хобот
        val tip = Offset(head.x + s * 0.55f + sin(walk * 0.5f) * s * 0.12f, c.y - s * 0.35f)
        path.reset()
        path.moveTo(head.x + s * 0.3f, head.y)
        path.quadraticTo(head.x + s * 0.75f, head.y + s * 0.4f, tip.x, tip.y)
        drawPath(path, ELEPHANT, style = Stroke(s * 0.26f, cap = StrokeCap.Round))
        // бивень
        drawLine(TUSK, Offset(head.x + s * 0.3f, head.y + s * 0.4f), Offset(head.x + s * 0.65f, head.y + s * 0.6f), s * 0.09f, StrokeCap.Round)
        // попона на спине и наголовник
        val cap = CAPARISON[tint[i]]
        drawRoundRect(cap, Offset(c.x - s * 0.95f, c.y - s * 2.05f), Size(s * 1.7f, s * 1.05f), androidx.compose.ui.geometry.CornerRadius(s * 0.25f))
        drawRoundRect(GOLD, Offset(c.x - s * 0.95f, c.y - s * 1.1f), Size(s * 1.7f, s * 0.14f), androidx.compose.ui.geometry.CornerRadius(s * 0.07f))
        path.reset()
        path.moveTo(head.x - s * 0.15f, head.y - s * 0.55f)
        path.lineTo(head.x + s * 0.45f, head.y - s * 0.3f)
        path.lineTo(head.x + s * 0.3f, head.y + s * 0.35f)
        path.lineTo(head.x - s * 0.2f, head.y + s * 0.1f)
        path.close()
        drawPath(path, cap)
        // огоньки по краю попоны
        for (j in 0..6) {
            val p = Offset(c.x - s * 0.88f + j * s * 0.26f, c.y - s * 1.03f)
            val on = sin(time * 4f + j * 1.3f + phase[i]) > -0.3f
            if (on) drawCircle(BULB_WARM.copy(alpha = 0.35f), 2.6f * d, p)
            drawCircle(BULB_WARM.copy(alpha = if (on) 1f else 0.35f), 1.1f * d, p)
        }
        drawCircle(BULB_WARM, 1.1f * d, Offset(head.x + s * 0.12f, head.y - s * 0.1f))
        drawCircle(Color.White.copy(alpha = 0.85f), s * 0.07f, Offset(head.x + s * 0.28f, head.y - s * 0.12f))
    }

    private fun DrawScope.kite(c: Offset, s: Float, col: Color, i: Int, d: Float) {
        val tilt = sin(time * 1.1f + phase[i]) * 12f
        rotate(tilt, c) {
            diamond(c, s * 0.8f, s * 1.1f)
            drawPath(path, col)
            drawLine(KITE_LINE, Offset(c.x, c.y - s * 1.1f), Offset(c.x, c.y + s * 1.1f), 0.8f * d)
            drawLine(KITE_LINE, Offset(c.x - s * 0.8f, c.y), Offset(c.x + s * 0.8f, c.y), 0.8f * d)
            // хвост волной с бантиками
            var prev = Offset(c.x, c.y + s * 1.1f)
            for (j in 1..6) {
                val p = Offset(c.x + sin(time * 3f + phase[i] + j * 0.9f) * s * 0.35f, c.y + s * 1.1f + j * s * 0.55f)
                drawLine(KITE_LINE, prev, p, 0.8f * d)
                if (j % 2 == 0) drawCircle(KITES[(tint[i] + j) % KITES.size], s * 0.14f, p)
                prev = p
            }
        }
    }

    private fun DrawScope.sun(d: Float) {
        val c = Offset(size.width * 0.88f, size.height * 0.05f)
        val r = min(size.height * 0.75f, 180f * d)
        val pulse = 0.85f + 0.15f * sin(time * 0.8f)
        drawCircle(Brush.radialGradient(listOf(SUN.copy(alpha = 0.35f * pulse), SUN.copy(alpha = 0f)), c, r), r, c)
        for (j in 0 until 9) {
            val t = Math.toRadians((time * 4f + j * 40f).toDouble())
            drawLine(
                SUN.copy(alpha = 0.12f), c,
                Offset(c.x + cos(t).toFloat() * r, c.y + sin(t).toFloat() * r), 5f * d, StrokeCap.Round
            )
        }
        drawCircle(SUN.copy(alpha = 0.55f), r * 0.14f, c)
    }

    private fun DrawScope.fullMoon(d: Float) {
        val r = min(size.height * 0.11f, 26f * d)
        val c = Offset(size.width - r * 2.2f, r * 1.8f)
        drawCircle(Brush.radialGradient(listOf(MOON.copy(alpha = 0.35f), MOON.copy(alpha = 0f)), c, r * 3.5f), r * 3.5f, c)
        drawCircle(MOON.copy(alpha = 0.9f), r, c)
        drawCircle(MOON_SHADE.copy(alpha = 0.35f), r * 0.22f, Offset(c.x - r * 0.3f, c.y - r * 0.15f))
        drawCircle(MOON_SHADE.copy(alpha = 0.25f), r * 0.15f, Offset(c.x + r * 0.35f, c.y + r * 0.3f))
    }

    private fun DrawScope.crescent(d: Float) {
        val r = min(size.height * 0.12f, 28f * d)
        val c = Offset(size.width - r * 2.2f, r * 1.8f)
        drawCircle(Brush.radialGradient(listOf(STAR.copy(alpha = 0.25f), STAR.copy(alpha = 0f)), c, r * 3f), r * 3f, c)
        val outer = Path().apply { addOval(Rect(c, r)) }
        val inner = Path().apply { addOval(Rect(Offset(c.x + r * 0.42f, c.y - r * 0.22f), r * 0.86f)) }
        path.reset()
        path.op(outer, inner, PathOperation.Difference)
        drawPath(path, STAR.copy(alpha = 0.92f))
        sparkle(Offset(c.x + r * 0.55f, c.y + r * 0.1f), r * 0.28f, STAR, d)
    }

    companion object {
        const val LAUNCH = 0.7f
        const val BURST = 1.4f
        const val SPARKS = 14
        val PETALS = listOf(Color(0xFFD32F2F), Color(0xFFE53935), Color(0xFFFF7043), Color(0xFFFFB300))
        val LANTERNS = listOf(Color(0xFFFFF3C4), Color(0xFFFFCC80), Color(0xFFF48FB1), Color(0xFF80DEEA), Color(0xFFC5E1A5))
        val WARM = Color(0xFFFFD180)
        val WIRE = Color(0x995D4037)
        val BULBS = listOf(Color(0xFFFF5252), Color(0xFFFFD740), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFE040FB))
        val KUDU_TAILS = listOf(Color(0xFFE53935), Color(0xFF43A047), Color(0xFF1E88E5), Color(0xFFFDD835))
        val KUDU_FRAME = Color(0xCC5D4037)
        val RAIN = Color(0x88CFE3F5)
        val FIREWORKS = listOf(
            Color(0xFFFFD54F), Color(0xFFFF5252), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFE040FB), Color(0xFFFFAB40)
        )
        // цвета флага Шри-Ланки: бордовый, золотой, зелёный, шафрановый
        val FLAG = listOf(Color(0xFF8D153A), Color(0xFFFFBE29), Color(0xFF00534E), Color(0xFFEB7400))
        val MARIGOLD = listOf(Color(0xFFFF9800), Color(0xFFFFB300), Color(0xFFFFC107))
        val MARIGOLD_CORE = Color(0xFFE65100)
        val SUN = Color(0xFFFFB74D)
        val KOKIS = Color(0xFFE2A54C)
        val KOKIS_DARK = Color(0xFFB9772C)
        val KAVUM = Color(0xFF6D3412)
        val KAVUM_LIGHT = Color(0xFF8F4C1E)
        val KAVUM_DARK = Color(0xFF4E230A)
        val KIRIBATH = Color(0xFFFFF7E3)
        val KIRIBATH_EDGE = Color(0xFFE6D3A3)
        val BANANA = Color(0xFFFFD54F)
        val ARALIYA = Color(0xF2FFFFFF)
        val ARALIYA_CORE = Color(0xFFFFD54F)
        val MOON = Color(0xFFFFF8E1)
        val MOON_SHADE = Color(0xFFBCAAA4)
        val HEARTS = listOf(Color(0xFFFF4081), Color(0xFFF06292), Color(0xFFE53935), Color(0xFFFF8A80))
        val BUBBLES = listOf(Color(0xFF80D8FF), Color(0xFFEA80FC), Color(0xFFB9F6CA), Color(0xFFFFFF8D))
        val CAPARISON = listOf(Color(0xFFC62828), Color(0xFF6A1B9A), Color(0xFF1565C0), Color(0xFF2E7D32))
        val ELEPHANT = Color(0xFF55565C)
        val TUSK = Color(0xFFFFF8E1)
        val BULB_WARM = Color(0xFFFFE57F)
        const val ELEPHANT_SPEED = 16f
        val GOLD = Color(0xFFFFD54F)
        val FLAME = Color(0xFFFFC046)
        val DIYA = Color(0xFFB4532A)
        val DIYA_RIM = Color(0xFF8A3A1A)
        val LILY = listOf(Color(0xFF7986CB), Color(0xFF9575CD), Color(0xFF64B5F6))
        val LILY_CORE = Color(0xFFFFC107)
        val FIREFLY = Color(0xFFD4FF5A)
        val KITES = listOf(Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFFFDD835), Color(0xFF43A047), Color(0xFF8E24AA))
        val KITE_LINE = Color(0xCC3E2723)
        val STAR = Color(0xFFFFE08A)
    }
}

/** Слой сезонного эффекта над клавишами. Ничего не рисует и не считает, если эффект выключен. */
@Composable
internal fun BoxScope.SeasonalLayer(settings: KeyboardSettings) {
    if (!settings.seasonalEffects) return
    val today = LocalDate.now()
    val season = remember(settings.seasonalMode, settings.seasonalOff, today) {
        Seasons.resolve(settings.seasonalMode, off = settings.seasonalOff)
    } ?: return
    // кадры идут только пока клавиатура на экране
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return
    val field = remember(season, settings.seasonalDensity) {
        SeasonField(season, Seasons.count(season, settings.seasonalDensity))
    }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(field) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // ~30 кадров в секунду: глазу хватает, батарее легче
            if (now - last < 30_000_000L) continue
            field.step(((now - last) / 1_000_000_000f).coerceAtMost(0.05f))
            last = now
            frame.longValue = now
        }
    }
    Canvas(Modifier.matchParentSize()) {
        if (frame.longValue < 0L) return@Canvas
        field.resize(size.width / density, size.height / density)
        with(field) { render() }
    }
}
