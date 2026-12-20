package pe.aura.wallpaper.finance

import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.util.UUID

/**
 * Bloque opcional "caprichosRegistro" de la nota "Finanzas del mes". Si falta o viene a medias,
 * se usan los valores por defecto; nunca falla.
 */
data class WhimConfig(
    val activo: Boolean = true,
    val categorias: List<String> = DEFAULT_CATEGORIES,
    /** Límites superiores de los tramos de costo (S/): [40, 100, 250] → 0–40, 40–100, 100–250, más de 250. */
    val tramos: List<Double> = DEFAULT_BANDS,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("activo", activo)
        put("categorias", JSONArray(categorias))
        put("tramos", JSONArray(tramos.map { if (it % 1.0 == 0.0) it.toLong() else it }))
    }

    companion object {
        val DEFAULT_CATEGORIES = listOf("Comida", "Salida", "Cultura", "Paseo", "Compras", "Otro")
        val DEFAULT_BANDS = listOf(40.0, 100.0, 250.0)
        val WITH_WHOM = listOf("Solo", "Amigos", "Familia", "Pareja", "Otro")
        const val ALONE = "Solo"

        fun parse(o: JSONObject?): WhimConfig {
            o ?: return WhimConfig()
            val cats = o.optJSONArray("categorias")?.let { a ->
                (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }.distinct()
            }?.takeIf { it.isNotEmpty() } ?: DEFAULT_CATEGORIES
            val bands = o.optJSONArray("tramos")?.let { a ->
                (0 until a.length()).mapNotNull { (a.opt(it) as? Number)?.toDouble()?.takeIf { v -> v > 0 } }.distinct().sorted()
            }?.takeIf { it.isNotEmpty() } ?: DEFAULT_BANDS
            val activo = when (val v = o.opt("activo")) {
                is Boolean -> v
                is String -> v.trim().lowercase() !in setOf("false", "no", "0")
                else -> true
            }
            return WhimConfig(activo, cats, bands)
        }
    }
}

/** Un capricho registrado: cuánto costó y cuánto se disfrutó. */
data class Whim(
    val id: String,
    val fecha: LocalDate,
    val hora: LocalTime,
    val monto: Double,
    val categoria: String,
    /** 1–10. */
    val disfrute: Int,
    val conQuien: String? = null,
    /** "¿Lo recordaré en un mes?" (null = sin responder). */
    val recordare: Boolean? = null,
    val nota: String? = null,
) {
    val at: LocalDateTime get() = fecha.atTime(hora)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fecha", fecha.toString())
        put("hora", hora.toString())
        put("monto", monto)
        put("categoria", categoria)
        put("disfrute", disfrute)
        conQuien?.let { put("conQuien", it) }
        recordare?.let { put("recordare", it) }
        nota?.let { put("nota", it) }
    }

    companion object {
        /** Valida y crea un registro. Monto > 0 y disfrute 1–10; si no, falla con el motivo. */
        fun create(
            monto: Double?, categoria: String, disfrute: Int?, at: LocalDateTime,
            conQuien: String? = null, recordare: Boolean? = null, nota: String? = null,
            id: String = UUID.randomUUID().toString().take(8),
        ): Result<Whim> = runCatching {
            WhimLogic.problem(monto, disfrute)?.let { throw IllegalArgumentException(it) }
            Whim(
                id, at.toLocalDate(), at.toLocalTime().withSecond(0).withNano(0), Money.round1(monto!!),
                categoria.trim().ifEmpty { "Otro" }, disfrute!!,
                conQuien?.trim()?.ifEmpty { null }, recordare, nota?.trim()?.replace('\n', ' ')?.ifEmpty { null },
            )
        }

        /** Lector tolerante: devuelve null si falta lo esencial o los valores no son válidos. */
        fun parse(o: JSONObject): Whim? = runCatching {
            val monto = (o.opt("monto") as? Number)?.toDouble()
            val disfrute = (o.opt("disfrute") as? Number)?.toInt()
            if (WhimLogic.problem(monto, disfrute) != null) return null
            Whim(
                id = o.optString("id", "").ifEmpty { return null },
                fecha = LocalDate.parse(o.getString("fecha")),
                hora = runCatching { LocalTime.parse(o.optString("hora", "12:00").padStart(5, '0')) }.getOrDefault(LocalTime.NOON),
                monto = monto!!,
                categoria = o.optString("categoria", "").ifEmpty { "Otro" },
                disfrute = disfrute!!,
                conQuien = o.optString("conQuien", "").ifEmpty { null },
                recordare = if (o.has("recordare") && !o.isNull("recordare")) o.optBoolean("recordare") else null,
                nota = o.optString("nota", "").ifEmpty { null },
            )
        }.getOrNull()
    }
}

/** Disfrute por categoría. [per10] = disfrute promedio ÷ costo promedio × 10. */
data class CategoryStat(val categoria: String, val count: Int, val avgEnjoy: Double, val avgCost: Double, val per10: Double)

/** Disfrute promedio en un tramo de costo (desde, hasta]; [hasta] null = sin tope. */
data class BandStat(val desde: Double, val hasta: Double?, val count: Int, val avgEnjoy: Double?, val flattens: Boolean) {
    val label: String get() = if (hasta == null) "más de ${Money.fmt(desde)}" else "${Money.fmt(desde)}–${Money.fmt(hasta)}"
}

data class WhimSummary(
    val month: YearMonth,
    val count: Int,
    val total: Double,
    val avgEnjoy: Double?,
    /** ≥ [WhimLogic.MIN_RECORDS] registros: hay datos para conclusiones. */
    val enoughData: Boolean,
    val byCategory: List<CategoryStat>,
    val bands: List<BandStat>,
    /** % de registros (con respuesta) que se recordarían en un mes. */
    val rememberPct: Double?,
    val aloneAvg: Double?,
    val companyAvg: Double?,
) {
    /** Tramo desde el cual "se aplana" (null si no hay). */
    val flatBand: BandStat? get() = bands.firstOrNull { it.flattens }
}

/** Lógica pura de "¿Valió la pena?". */
object WhimLogic {
    const val MIN_RECORDS = 8

    /** Motivo por el que un registro no es válido (null = válido). */
    fun problem(monto: Double?, disfrute: Int?): String? = when {
        monto == null || monto.isNaN() -> "Falta el monto"
        monto <= 0 -> "El monto debe ser mayor que 0"
        disfrute == null -> "Falta el disfrute"
        disfrute !in 1..10 -> "El disfrute va de 1 a 10"
        else -> null
    }

    fun ofMonth(whims: List<Whim>, month: YearMonth): List<Whim> =
        whims.filter { YearMonth.from(it.fecha) == month }.sortedWith(compareBy({ it.fecha }, { it.hora }, { it.id }))

    private fun avg(xs: List<Double>): Double? = if (xs.isEmpty()) null else Money.round1(xs.average())

    fun byCategory(whims: List<Whim>): List<CategoryStat> =
        whims.groupBy { it.categoria }.map { (cat, ws) ->
            val enjoy = ws.map { it.disfrute.toDouble() }.average()
            val cost = ws.map { it.monto }.average()
            val per10 = enjoy * 10 / cost
            per10 to CategoryStat(cat, ws.size, Money.round1(enjoy), Money.round1(cost), Money.round1(per10))
        }.sortedWith(compareByDescending<Pair<Double, CategoryStat>> { it.first }.thenBy { it.second.categoria }).map { it.second }

    /**
     * Curva por tramos (desde, hasta]. Marca el primer tramo cuyo disfrute promedio sube menos de 1 punto
     * frente al tramo anterior con datos: "aquí se aplana".
     */
    fun bands(whims: List<Whim>, limits: List<Double>): List<BandStat> {
        val edges = listOf(0.0) + limits.sorted()
        val raw = edges.mapIndexed { i, from ->
            val to = edges.getOrNull(i + 1)
            val ws = whims.filter { it.monto > from && (to == null || it.monto <= to) }
            Triple(from, to, ws)
        }
        var prev: Double? = null
        var marked = false
        return raw.map { (from, to, ws) ->
            val a = avg(ws.map { it.disfrute.toDouble() })
            val flat = !marked && a != null && prev != null && a - prev!! < 1.0
            if (flat) marked = true
            if (a != null) prev = a
            BandStat(from, to, ws.size, a, flat)
        }
    }

    fun summary(all: List<Whim>, month: YearMonth, cfg: WhimConfig): WhimSummary {
        val ws = ofMonth(all, month)
        val answered = ws.mapNotNull { it.recordare }
        val withWhom = ws.filter { it.conQuien != null }
        return WhimSummary(
            month = month,
            count = ws.size,
            total = Money.round1(ws.sumOf { it.monto }),
            avgEnjoy = avg(ws.map { it.disfrute.toDouble() }),
            enoughData = ws.size >= MIN_RECORDS,
            byCategory = byCategory(ws),
            bands = bands(ws, cfg.tramos),
            rememberPct = if (answered.isEmpty()) null else Money.round1(answered.count { it } * 100.0 / answered.size),
            aloneAvg = avg(withWhom.filter { it.conQuien == WhimConfig.ALONE }.map { it.disfrute.toDouble() }),
            companyAvg = avg(withWhom.filter { it.conQuien != WhimConfig.ALONE }.map { it.disfrute.toDouble() }),
        )
    }

    /**
     * Cuánto queda hoy para caprichos: el tope de hoy ([caprichosHoy], de Wallet.compute) menos lo registrado
     * hoy después de ingresar el saldo. Negativo = te pasaste.
     */
    fun leftToday(caprichosHoy: Double, whims: List<Whim>, balanceAt: LocalDateTime, now: LocalDateTime): Double =
        Money.round1(caprichosHoy - whims.filter { it.fecha == now.toLocalDate() && !it.at.isBefore(balanceAt.withSecond(0).withNano(0)) }.sumOf { it.monto })
}

/** Nota "Caprichos — registro AAAA-MM.md": tabla legible + resumen + bloque json para leerla de vuelta. */
object WhimLedger {

    fun fileName(month: YearMonth) = "Caprichos — registro $month.md"

    fun markdown(month: YearMonth, all: List<Whim>, cfg: WhimConfig, writtenAt: Long = System.currentTimeMillis()): String {
        val ws = WhimLogic.ofMonth(all, month)
        val s = WhimLogic.summary(ws, month, cfg)
        val sb = StringBuilder()
        sb.appendLine("# Caprichos — registro $month")
        sb.appendLine()
        sb.appendLine("_Escrito: ${FinanceLedger.stamp(writtenAt)}. Lo escribe Aura: no lo edites a mano; registra o corrige en la app._")
        sb.appendLine()
        sb.appendLine("| Registros | Total | Disfrute promedio |")
        sb.appendLine("|---:|---:|---:|")
        sb.appendLine("| ${s.count} | ${Money.fmt(s.total)} | ${s.avgEnjoy?.let { Money.fmt(it) } ?: "—"} |")
        sb.appendLine()
        sb.appendLine("## Registros")
        sb.appendLine()
        sb.appendLine("| Fecha | Monto | Categoría | Disfrute | Con quién | ¿Recordaré? | Nota |")
        sb.appendLine("|---|---:|---|---:|---|---|---|")
        ws.forEach { w ->
            val rec = when (w.recordare) { true -> "sí"; false -> "no"; null -> "" }
            sb.appendLine("| ${w.fecha} ${w.hora} | ${Money.fmt(w.monto)} | ${cell(w.categoria)} | ${w.disfrute} | ${cell(w.conQuien ?: "")} | $rec | ${cell(w.nota ?: "")} |")
        }
        sb.appendLine()
        sb.appendLine("## Disfrute por cada S/ 10")
        sb.appendLine()
        if (!s.enoughData) sb.appendLine("_Faltan datos: ${s.count} de ${WhimLogic.MIN_RECORDS} registros._\n")
        sb.appendLine("| Categoría | Registros | Disfrute | Costo promedio | Por S/ 10 |")
        sb.appendLine("|---|---:|---:|---:|---:|")
        s.byCategory.forEach { c ->
            sb.appendLine("| ${cell(c.categoria)} | ${c.count} | ${Money.fmt(c.avgEnjoy)} | ${Money.fmt(c.avgCost)} | ${Money.fmt(c.per10)} |")
        }
        sb.appendLine()
        sb.appendLine("## Curva por tramo de costo")
        sb.appendLine()
        sb.appendLine("| Tramo (S/) | Registros | Disfrute promedio | |")
        sb.appendLine("|---|---:|---:|---|")
        s.bands.forEach { b ->
            sb.appendLine("| ${b.label} | ${b.count} | ${b.avgEnjoy?.let { Money.fmt(it) } ?: "—"} | ${if (b.flattens) "aquí se aplana" else ""} |")
        }
        sb.appendLine()
        sb.appendLine("## Datos (para Aura)")
        sb.appendLine()
        sb.appendLine("```json")
        sb.appendLine(JSONObject().put("version", 1).put("mes", month.toString()).put("caprichos", JSONArray(ws.map { it.toJson() })).toString(2))
        sb.appendLine("```")
        return sb.toString()
    }

    /** Registros guardados en la nota (vacío si no hay bloque o no se puede leer). */
    fun parse(markdown: String): List<Whim> = runCatching {
        val arr = JSONObject(NoteJson.extract(markdown).trim()).optJSONArray("caprichos") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(Whim::parse) }
    }.getOrDefault(emptyList())

    private fun cell(s: String) = s.replace("|", "\\|")
}
