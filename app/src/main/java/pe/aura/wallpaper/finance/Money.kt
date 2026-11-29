package pe.aura.wallpaper.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Redondeo y formato de montos: coma decimal y espacio de miles ("3 000", "35,5"). */
object Money {
    private const val NBSP = ' '
    private val ES = Locale.forLanguageTag("es-PE")

    fun round1(x: Double): Double = BigDecimal.valueOf(x).setScale(1, RoundingMode.HALF_UP).toDouble()

    /** 3000.0 → "3 000"; 35.5 → "35,5"; -12.5 → "−12,5". */
    fun fmt(x: Double): String {
        val tenths = Math.round(abs(round1(x)) * 10)
        val whole = (tenths / 10).toString().reversed().chunked(3).joinToString(NBSP.toString()).reversed()
        val dec = tenths % 10
        val sign = if (round1(x) < 0) "−" else ""
        return sign + whole + if (dec != 0L) ",$dec" else ""
    }

    fun pen(x: Double): String = "S/$NBSP${fmt(x)}"

    fun usd(x: Double): String = "US$$NBSP${fmt(x)}"

    /** "5-dic" */
    fun day(d: LocalDate): String = "${d.dayOfMonth}-${month(d)}"

    /** "dic" */
    fun month(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("MMM", ES)).take(3).lowercase()

    /** "lun", "mar", "mié"… */
    fun dow(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE", ES)).take(3).lowercase()

    /** Lee "280", "280,5" o "1 200.5" escritos por el usuario. */
    fun parseInput(s: String): Double? = s.replace(NBSP.toString(), "").replace(" ", "").replace(',', '.').toDoubleOrNull()
}
