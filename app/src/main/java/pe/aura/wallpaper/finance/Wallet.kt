package pe.aura.wallpaper.finance

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** Un gasto necesario que sale del saldo de la billetera a cierta hora (desayuno, almuerzo, pasaje…). */
data class Need(val nombre: String, val monto: Double, val hora: LocalTime)

/**
 * Billetera semanal que cubre necesarios + caprichos (bloque opcional de la nota de finanzas).
 * Se reconoce por su contenido ("necesariosPorDia"), no por el nombre de la clave.
 */
data class WalletConfig(
    val nombre: String,
    val semanas: WeekMode = WeekMode.LUNES,
    val necesarios: Map<DayOfWeek, List<Need>> = emptyMap(),
) {
    fun needsOn(day: DayOfWeek): List<Need> = necesarios[day].orEmpty().sortedBy { it.hora }

    fun toJson(): JSONObject = JSONObject().apply {
        put("nombre", nombre)
        put("semanas", if (semanas == WeekMode.LUNES) "lunes" else "dia1")
        put("necesariosPorDia", JSONObject().apply {
            DayOfWeek.values().forEach { d ->
                put(DAY_KEYS[d.value - 1], JSONArray(needsOn(d).map { n ->
                    JSONObject().put("nombre", n.nombre).put("monto", n.monto).put("hora", n.hora.toString())
                }))
            }
        })
    }

    companion object {
        val DAY_KEYS = listOf("lun", "mar", "mie", "jue", "vie", "sab", "dom")
        private val DAY_ALIASES: Map<String, DayOfWeek> = buildMap {
            val es = listOf("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo")
            val en = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
            DayOfWeek.values().forEachIndexed { i, d ->
                put(DAY_KEYS[i], d); put(es[i], d); put(en[i], d); put(en[i].take(3), d)
            }
            put("mié", DayOfWeek.WEDNESDAY); put("miércoles", DayOfWeek.WEDNESDAY)
            put("sáb", DayOfWeek.SATURDAY); put("sábado", DayOfWeek.SATURDAY)
        }

        /** Busca en la raíz del plan el primer bloque con "necesariosPorDia" (alias "needsPerDay"). */
        fun find(root: JSONObject): WalletConfig? {
            val key = root.keys().asSequence().firstOrNull { k ->
                root.optJSONObject(k)?.let { it.has("necesariosPorDia") || it.has("needsPerDay") } == true
            } ?: return null
            return parse(root.getJSONObject(key))
        }

        fun parse(o: JSONObject): WalletConfig {
            val days = o.optJSONObject("necesariosPorDia") ?: o.optJSONObject("needsPerDay") ?: JSONObject()
            val map = mutableMapOf<DayOfWeek, List<Need>>()
            days.keys().forEach { k ->
                val day = DAY_ALIASES[k.trim().lowercase()] ?: return@forEach
                val arr = days.optJSONArray(k) ?: JSONArray()
                val needs = (0 until arr.length()).mapNotNull { i ->
                    val n = arr.optJSONObject(i) ?: return@mapNotNull null
                    val hora = (n.optString("hora", "").ifEmpty { n.optString("time", "") })
                        .let { runCatching { LocalTime.parse(it.trim().padStart(5, '0')) }.getOrNull() } ?: return@mapNotNull null
                    Need(
                        nombre = n.optString("nombre", "").ifEmpty { n.optString("name", "Necesario") },
                        monto = if (n.has("monto")) n.optDouble("monto", 0.0) else n.optDouble("amount", 0.0),
                        hora = hora,
                    )
                }
                if (needs.isNotEmpty()) map[day] = map[day].orEmpty() + needs
            }
            val semanas = (o.optString("semanas", "").ifEmpty { o.optString("weeks", "lunes") }).lowercase()
            return WalletConfig(
                nombre = o.optString("nombre", "").ifEmpty { o.optString("name", "Billetera") },
                semanas = if (semanas == "dia1") WeekMode.DIA1 else WeekMode.LUNES,
                necesarios = map,
            )
        }
    }
}

/** Resultado de "caprichos de hoy". */
data class WalletResult(
    /** Saldo usado en el cálculo (estimado si se quedó viejo). */
    val balance: Double,
    /** true si se restaron necesarios cuya hora pasó desde que se ingresó el saldo. */
    val estimated: Boolean,
    /** Necesarios pendientes hasta el fin de semana (incluye los de hoy que aún no llegan). */
    val pending: Double,
    /** Días que faltan, incluido hoy. */
    val days: Int,
    val free: Double,
    val caprichosHoy: Double,
    /** Si el libre es negativo: cuánto falta para los necesarios. */
    val shortfall: Double?,
    /** Necesarios de hoy que aún no llegan. */
    val todayLeft: List<Need>,
)

/** Cálculo de "caprichos de hoy" (puro, sin Android). */
object WalletLogic {

    /** Último día de la semana que contiene [today]: domingo ("lunes") o fin del bloque del mes ("dia1"). */
    fun weekEnd(today: LocalDate, mode: WeekMode): LocalDate = when (mode) {
        WeekMode.LUNES -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        WeekMode.DIA1 -> {
            val block = ((today.dayOfMonth - 1) / 7) * 7 + 7
            val last = today.lengthOfMonth()
            today.withDayOfMonth(if (block > 28) last else block)
        }
    }

    /** Días que faltan, incluido hoy (lunes = 7, domingo = 1 en modo "lunes"). */
    fun daysLeft(today: LocalDate, mode: WeekMode): Int =
        (java.time.temporal.ChronoUnit.DAYS.between(today, weekEnd(today, mode)) + 1).toInt()

    /** Necesarios pendientes: los de hoy cuya hora no llegó + todos los de los días siguientes de la semana. */
    fun pending(cfg: WalletConfig, now: LocalDateTime): List<Pair<LocalDate, Need>> {
        val end = weekEnd(now.toLocalDate(), cfg.semanas)
        return generateSequence(now.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }
            .flatMap { d -> cfg.needsOn(d.dayOfWeek).map { d to it } }
            .filter { (d, n) -> d.atTime(n.hora).isAfter(now) }
            .toList()
    }

    /** Necesarios cuya hora cayó en (desde, hasta]: se asumen pagados con el saldo ingresado. */
    fun paidBetween(cfg: WalletConfig, from: LocalDateTime, to: LocalDateTime): Double {
        if (!to.isAfter(from)) return 0.0
        return generateSequence(from.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(to.toLocalDate()) }
            .flatMap { d -> cfg.needsOn(d.dayOfWeek).map { d.atTime(it.hora) to it.monto } }
            .filter { (t, _) -> t.isAfter(from) && !t.isAfter(to) }
            .sumOf { it.second }
    }

    fun compute(cfg: WalletConfig, balance: Double, enteredAt: LocalDateTime, now: LocalDateTime): WalletResult {
        val spent = paidBetween(cfg, enteredAt, now)
        val current = Money.round1(balance - spent)
        val pendingList = pending(cfg, now)
        val pending = Money.round1(pendingList.sumOf { it.second.monto })
        val days = daysLeft(now.toLocalDate(), cfg.semanas)
        val free = Money.round1(current - pending)
        val today = now.toLocalDate()
        return WalletResult(
            balance = current,
            estimated = spent > 0,
            pending = pending,
            days = days,
            free = free,
            caprichosHoy = if (free <= 0) 0.0 else Money.round1(free / days),
            shortfall = if (free < 0) Money.round1(-free) else null,
            todayLeft = pendingList.filter { it.first == today }.map { it.second },
        )
    }
}
