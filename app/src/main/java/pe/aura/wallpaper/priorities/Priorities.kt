package pe.aura.wallpaper.priorities

import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import pe.aura.wallpaper.finance.Money
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Un compromiso con fecha (de la nota "Prioridades — JSON"; la escribe Claude, Aura solo la lee). */
data class Priority(
    val id: String,
    val titulo: String,
    val fecha: LocalDate,
    val proyecto: String? = null,
    val inicio: LocalDate? = null,
    val meta: Double? = null,
    val unidad: String? = null,
    /** Avance según la nota a la fecha "actualizado". */
    val avance: Double = 0.0,
    val siguiente: String? = null,
    val principal: Boolean = false,
)

/** Contenido de la nota. [prioridades] trae como máximo [MAX]; [omitidas] cuenta las que quedaron fuera. */
data class PrioritiesData(
    val actualizado: LocalDate?,
    val prioridades: List<Priority>,
    val omitidas: Int = 0,
    /** Elementos ignorados por no traer id, título o fecha válidos. */
    val invalidas: Int = 0,
) {
    companion object {
        const val MAX = 5

        /**
         * Lee el primer bloque ```json (o el texto entero). Lanza excepción si el JSON es inválido; los elementos
         * sin id, título o fecha se ignoran. Si hay más de [MAX], quedan las de fecha más cercana a [today]
         * (primero las que vienen, luego las vencidas más recientes).
         */
        fun parse(raw: String, today: LocalDate): PrioritiesData {
            val o = JSONObject(NoteJson.extract(raw).trim())
            val arr = o.optJSONArray("prioridades") ?: o.optJSONArray("priorities") ?: JSONArray()
            val objs = (0 until arr.length()).map { arr.opt(it) }
            val parsed = objs.mapNotNull { (it as? JSONObject)?.let(::parseOne) }
            val chosen = parsed.sortedWith(
                compareBy<Priority>({ if (it.fecha.isBefore(today)) 1 else 0 }, { Math.abs(ChronoUnit.DAYS.between(today, it.fecha)) }, { it.id }),
            ).take(MAX).sortedWith(compareBy({ it.fecha }, { it.id }))
            return PrioritiesData(
                actualizado = o.str("actualizado", "updated")?.let(::date),
                prioridades = chosen,
                omitidas = parsed.size - chosen.size,
                invalidas = objs.size - parsed.size,
            )
        }

        private fun parseOne(o: JSONObject): Priority? {
            val id = o.str("id") ?: return null
            val titulo = o.str("titulo", "título", "title") ?: return null
            val fecha = o.str("fecha", "date", "vence")?.let(::date) ?: return null
            return Priority(
                id = id,
                titulo = titulo,
                fecha = fecha,
                proyecto = o.str("proyecto", "project"),
                inicio = o.str("inicio", "start")?.let(::date),
                meta = o.num("meta", "goal")?.takeIf { it > 0 },
                unidad = o.str("unidad", "unit"),
                avance = o.num("avance", "progress") ?: 0.0,
                siguiente = o.str("siguiente", "next"),
                principal = when (val p = o.opt("principal") ?: o.opt("main")) {
                    is Boolean -> p
                    is String -> p.trim().lowercase() in setOf("true", "sí", "si", "yes")
                    else -> false
                },
            )
        }

        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()

        private fun JSONObject.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) optString(k, "").trim().takeIf { it.isNotEmpty() } else null
        }

        private fun JSONObject.num(vararg keys: String): Double? = keys.firstNotNullOfOrNull { k ->
            if (!has(k) || isNull(k)) null else when (val v = opt(k)) {
                is Number -> v.toDouble()
                is String -> v.trim().replace(',', '.').toDoubleOrNull()
                else -> null
            }
        }
    }
}

enum class MoveKind { SUMA, RESTA, HECHA }

/** Un movimiento registrado en la app: +1, −1 o "siguiente acción hecha". */
data class Move(
    val id: String,
    val prioridad: String,
    val at: LocalDateTime,
    val kind: MoveKind,
    val nota: String? = null,
) {
    val delta: Int get() = when (kind) { MoveKind.SUMA -> 1; MoveKind.RESTA -> -1; MoveKind.HECHA -> 0 }

    val label: String get() = when (kind) { MoveKind.SUMA -> "+1"; MoveKind.RESTA -> "−1"; MoveKind.HECHA -> "hecha" }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("prioridad", prioridad); put("at", at.toString())
        put("tipo", when (kind) { MoveKind.SUMA -> "+1"; MoveKind.RESTA -> "-1"; MoveKind.HECHA -> "hecha" })
        nota?.let { put("nota", it) }
    }

    companion object {
        fun new(prioridad: String, kind: MoveKind, at: LocalDateTime, nota: String? = null) =
            Move(UUID.randomUUID().toString().take(8), prioridad, at.withNano(0), kind, nota?.trim()?.replace('\n', ' ')?.ifEmpty { null })

        fun parse(o: JSONObject): Move? = runCatching {
            val kind = when (o.optString("tipo")) { "+1" -> MoveKind.SUMA; "-1", "−1" -> MoveKind.RESTA; "hecha" -> MoveKind.HECHA; else -> return null }
            Move(
                o.getString("id"), o.getString("prioridad"), LocalDateTime.parse(o.getString("at")), kind,
                o.optString("nota", "").ifEmpty { null },
            )
        }.getOrNull()
    }
}

enum class Status { CUMPLIDA, A_TIEMPO, EN_RIESGO, VENCIDA, SIN_META }

/** Una prioridad con su avance combinado (nota + registro) y su estado a [today]. */
data class PriorityView(
    val p: Priority,
    val avance: Double,
    val status: Status,
    /** Días hasta la fecha (negativo = ya pasó). */
    val daysLeft: Long,
    /** Fracción del plazo transcurrida (0–1) o null sin inicio. */
    val elapsed: Double?,
    /** La "siguiente" acción ya se marcó como hecha (por su texto, sin importar "actualizado"; hasta que la nota traiga otra). */
    val nextDone: Boolean,
)

/** Lógica pura de Prioridades. */
object PrioritiesLogic {

    /**
     * Movimientos que cuentan sobre el avance de la nota: los registrados DESPUÉS del día "actualizado"
     * (los de ese mismo día se asumen ya incluidos por Claude). Sin "actualizado", cuentan todos.
     */
    fun counted(moves: List<Move>, actualizado: LocalDate?): List<Move> =
        moves.filter { actualizado == null || it.at.toLocalDate().isAfter(actualizado) }

    fun avance(p: Priority, moves: List<Move>, actualizado: LocalDate?): Double =
        (p.avance + counted(moves.filter { it.prioridad == p.id }, actualizado).sumOf { it.delta }).coerceAtLeast(0.0)

    /** Fracción del plazo transcurrido entre inicio y fecha (0–1); null sin inicio o con plazo vacío. */
    fun elapsed(p: Priority, today: LocalDate): Double? {
        val start = p.inicio ?: return null
        val total = ChronoUnit.DAYS.between(start, p.fecha)
        if (total <= 0) return null
        return (ChronoUnit.DAYS.between(start, today).toDouble() / total).coerceIn(0.0, 1.0)
    }

    /**
     * Cumplida: avance ≥ meta. Vencida: pasó la fecha sin cumplir. A tiempo: avance/meta ≥ fracción del plazo
     * transcurrido (sin inicio, a tiempo hasta la fecha). En riesgo: por debajo. Sin meta: solo vencida o sin meta.
     */
    fun status(p: Priority, avance: Double, today: LocalDate): Status {
        val meta = p.meta
        if (meta != null && avance >= meta) return Status.CUMPLIDA
        if (today.isAfter(p.fecha)) return Status.VENCIDA
        if (meta == null) return Status.SIN_META
        val frac = elapsed(p, today) ?: return Status.A_TIEMPO
        return if (avance / meta >= frac) Status.A_TIEMPO else Status.EN_RIESGO
    }

    fun view(p: Priority, moves: List<Move>, actualizado: LocalDate?, today: LocalDate): PriorityView {
        val a = avance(p, moves, actualizado)
        val done = p.siguiente != null && moves.any { it.prioridad == p.id && it.kind == MoveKind.HECHA && it.nota == p.siguiente }
        return PriorityView(p, a, status(p, a, today), ChronoUnit.DAYS.between(today, p.fecha), elapsed(p, today), done)
    }

    fun views(data: PrioritiesData, moves: List<Move>, today: LocalDate): List<PriorityView> =
        data.prioridades.sortedWith(compareBy({ it.fecha }, { it.id })).map { view(it, moves, data.actualizado, today) }

    fun statusLabel(s: Status) = when (s) {
        Status.CUMPLIDA -> "Cumplida"
        Status.A_TIEMPO -> "A tiempo"
        Status.EN_RIESGO -> "En riesgo"
        Status.VENCIDA -> "Vencida"
        Status.SIN_META -> "Sin meta"
    }

    fun num(x: Double): String = Money.fmt(x)

    /** "4 de 15 conversaciones" (o "4 conversaciones" sin meta). */
    fun progressText(v: PriorityView): String {
        val unit = v.p.unidad?.let { " $it" } ?: ""
        return if (v.p.meta == null) "${num(v.avance)}$unit" else "${num(v.avance)} de ${num(v.p.meta)}$unit"
    }

    fun daysText(days: Long): String = when {
        days > 1 -> "faltan $days días"
        days == 1L -> "falta 1 día"
        days == 0L -> "vence hoy"
        days == -1L -> "venció ayer"
        else -> "venció hace ${-days} días"
    }

    /** La prioridad del fondo: la "principal" o, si no hay, la de fecha más cercana sin cumplir. */
    fun featured(views: List<PriorityView>): PriorityView? =
        views.firstOrNull { it.p.principal }
            ?: views.filter { it.status != Status.CUMPLIDA }.minWithOrNull(compareBy({ Math.abs(it.daysLeft) }, { it.daysLeft < 0 }, { it.p.id }))

    /** "15-ene · conversaciones 4/15 · faltan 26 días" */
    fun wallpaperLine(views: List<PriorityView>): String? {
        val v = featured(views) ?: return null
        val unit = v.p.unidad?.let { "$it " } ?: ""
        val progress = if (v.p.meta == null) "$unit${num(v.avance)}" else "$unit${num(v.avance)}/${num(v.p.meta)}"
        return "${Money.day(v.p.fecha)} · $progress · ${daysText(v.daysLeft)}"
    }
}

/** Nota "Prioridades — registro.md": tabla por compromiso + historial + bloque json para leerla de vuelta. */
object PrioritiesLedger {
    const val FILE_NAME = "Prioridades — registro.md"
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun markdown(data: PrioritiesData?, moves: List<Move>, today: LocalDate, writtenAt: LocalDateTime = LocalDateTime.now()): String {
        val sb = StringBuilder()
        sb.appendLine("# Prioridades — registro")
        sb.appendLine()
        sb.appendLine("_Escrito: ${writtenAt.format(STAMP)}. Lo escribe Aura: no lo edites a mano; los compromisos viven en «Prioridades — JSON»._")
        sb.appendLine()
        sb.appendLine("## Compromisos")
        sb.appendLine()
        sb.appendLine("| id | Título | Avance | Meta | Estado | Fecha |")
        sb.appendLine("|---|---|---:|---:|---|---|")
        if (data != null) PrioritiesLogic.views(data, moves, today).forEach { v ->
            sb.appendLine(
                "| ${cell(v.p.id)} | ${cell(v.p.titulo)} | ${PrioritiesLogic.num(v.avance)} | ${v.p.meta?.let { PrioritiesLogic.num(it) } ?: ""} | " +
                    "${PrioritiesLogic.statusLabel(v.status)} | ${v.p.fecha} |",
            )
        }
        sb.appendLine()
        sb.appendLine("## Historial")
        sb.appendLine()
        sb.appendLine("| Fecha y hora | id | Movimiento | Nota |")
        sb.appendLine("|---|---|---|---|")
        moves.sortedWith(compareByDescending<Move> { it.at }.thenBy { it.id }).forEach { m ->
            sb.appendLine("| ${m.at.format(STAMP)} | ${cell(m.prioridad)} | ${m.label} | ${cell(m.nota ?: "")} |")
        }
        sb.appendLine()
        sb.appendLine("## Datos (para Aura)")
        sb.appendLine()
        sb.appendLine("```json")
        sb.appendLine(JSONObject().put("version", 1).put("movimientos", JSONArray(moves.sortedWith(compareBy({ it.at }, { it.id })).map { it.toJson() })).toString(2))
        sb.appendLine("```")
        return sb.toString()
    }

    /** Movimientos guardados en la nota (vacío si no hay bloque o no se puede leer). */
    fun parse(markdown: String): List<Move> = runCatching {
        val arr = JSONObject(NoteJson.extract(markdown).trim()).optJSONArray("movimientos") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(Move::parse) }
    }.getOrDefault(emptyList())

    private fun cell(s: String) = s.replace("|", "\\|")
}
