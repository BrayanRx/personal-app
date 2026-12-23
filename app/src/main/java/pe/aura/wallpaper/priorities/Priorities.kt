package pe.aura.wallpaper.priorities

import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import pe.aura.wallpaper.finance.Money
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.text.Normalizer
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
    /** Desglose de pasos ("detalle"); vacío = no se muestra. */
    val detalle: List<Step> = emptyList(),
)

/**
 * Un paso del desglose. Se identifica por su texto normalizado ([key]), no por su posición: cambiar [descripcion],
 * [asunto] o [mensaje] no cambia si está hecho. Esos tres campos son privados: nunca van al registro ni al fondo.
 */
data class Step(
    val texto: String,
    val hecho: Boolean = false,
    val descripcion: String? = null,
    val asunto: String? = null,
    /** Mensaje listo para copiar o compartir; conserva los saltos de línea. */
    val mensaje: String? = null,
) {
    val key: String get() = key(texto)

    companion object {
        private val SPACES = Regex("\\s+")
        private val MARKS = Regex("\\p{M}+")

        /** Minúsculas, sin tildes, espacios colapsados y sin punto final: "  Probar con 3 Usuarios. " = "probar con 3 usuarios". */
        fun key(texto: String): String =
            Normalizer.normalize(texto, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
                .replace(SPACES, " ").trim().trimEnd('.', '…', ';').trim()
    }
}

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
                principal = bool(o.opt("principal") ?: o.opt("main")),
                detalle = steps(o.optJSONArray("detalle") ?: o.optJSONArray("pasos") ?: o.optJSONArray("steps")),
            )
        }

        private fun bool(v: Any?): Boolean = when (v) {
            is Boolean -> v
            is String -> v.trim().lowercase() in setOf("true", "sí", "si", "yes")
            else -> false
        }

        /** Pasos como texto o como { "texto", "hecho" }. Se ignoran los vacíos y los repetidos (mismo texto normalizado). */
        private fun steps(arr: JSONArray?): List<Step> {
            if (arr == null) return emptyList()
            val out = (0 until arr.length()).mapNotNull { i ->
                when (val v = arr.opt(i)) {
                    is String -> v.trim().takeIf { it.isNotEmpty() }?.let { Step(it) }
                    is JSONObject -> v.str("texto", "text", "paso")?.let {
                        Step(
                            it, bool(v.opt("hecho") ?: v.opt("done")),
                            descripcion = v.block("descripcion", "descripción", "description"),
                            asunto = v.block("asunto", "subject")?.replace(Regex("\\s*\\n\\s*"), " "),
                            mensaje = v.block("mensaje", "message"),
                        )
                    }
                    else -> null
                }
            }
            return out.filter { it.key.isNotEmpty() }.distinctBy { it.key }
        }

        private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()

        private fun JSONObject.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) optString(k, "").trim().takeIf { it.isNotEmpty() } else null
        }

        /** Texto de varias líneas: conserva los saltos internos (normaliza \r\n) y quita espacios al inicio y al final. */
        private fun JSONObject.block(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) (opt(k) as? String)?.replace("\r\n", "\n")?.replace('\r', '\n')?.trim()?.takeIf { it.isNotEmpty() } else null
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

enum class MoveKind { SUMA, RESTA, HECHA, PASO }

/**
 * Un movimiento registrado en la app: +1, −1, "siguiente acción hecha" o "paso" (marca o desmarca un paso del
 * desglose: [nota] = texto del paso, [hecho] = nuevo estado).
 */
data class Move(
    val id: String,
    val prioridad: String,
    val at: LocalDateTime,
    val kind: MoveKind,
    val nota: String? = null,
    val hecho: Boolean? = null,
) {
    val delta: Int get() = when (kind) { MoveKind.SUMA -> 1; MoveKind.RESTA -> -1; else -> 0 }

    val label: String get() = when (kind) { MoveKind.SUMA -> "+1"; MoveKind.RESTA -> "−1"; MoveKind.HECHA -> "hecha"; MoveKind.PASO -> "paso" }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("prioridad", prioridad); put("at", at.toString())
        put("tipo", when (kind) { MoveKind.SUMA -> "+1"; MoveKind.RESTA -> "-1"; MoveKind.HECHA -> "hecha"; MoveKind.PASO -> "paso" })
        nota?.let { put("nota", it) }
        hecho?.let { put("hecho", it) }
    }

    companion object {
        fun new(prioridad: String, kind: MoveKind, at: LocalDateTime, nota: String? = null, hecho: Boolean? = null) =
            Move(UUID.randomUUID().toString().take(8), prioridad, at.withNano(0), kind, nota?.trim()?.replace('\n', ' ')?.ifEmpty { null }, hecho)

        /** Marca ([hecho] = true) o desmarca un paso. */
        fun step(prioridad: String, texto: String, hecho: Boolean, at: LocalDateTime) = new(prioridad, MoveKind.PASO, at, texto, hecho)

        fun parse(o: JSONObject): Move? = runCatching {
            val kind = when (o.optString("tipo")) {
                "+1" -> MoveKind.SUMA; "-1", "−1" -> MoveKind.RESTA; "hecha" -> MoveKind.HECHA; "paso" -> MoveKind.PASO
                else -> return null
            }
            val nota = o.optString("nota", "").ifEmpty { null }
            if (kind == MoveKind.PASO && (nota == null || o.opt("hecho") !is Boolean)) return null
            Move(
                o.getString("id"), o.getString("prioridad"), LocalDateTime.parse(o.getString("at")), kind,
                nota, if (kind == MoveKind.PASO) o.getBoolean("hecho") else null,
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
    /** Pasos del desglose con su estado combinado (JSON + registro), en el orden de la nota. */
    val pasos: List<StepView> = emptyList(),
    /** La "siguiente" acción ya se marcó como hecha (por su texto, sin importar "actualizado"; hasta que la nota traiga otra). */
    val nextDone: Boolean,
) {
    val pasosHechos: Int get() = pasos.count { it.hecho }
}

/** Un paso con su estado combinado: el último movimiento posterior a "actualizado" manda sobre el JSON. */
data class StepView(
    val texto: String,
    val hecho: Boolean,
    val key: String = Step.key(texto),
    val descripcion: String? = null,
    val asunto: String? = null,
    val mensaje: String? = null,
) {
    /** Trae algo que desplegar (descripción, asunto o mensaje). */
    val hasExtra: Boolean get() = descripcion != null || asunto != null || mensaje != null
}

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
        return PriorityView(p, a, status(p, a, today), ChronoUnit.DAYS.between(today, p.fecha), elapsed(p, today), steps(p, moves, actualizado), done)
    }

    /**
     * Estado de cada paso: el JSON ("hecho") salvo que haya movimientos "paso" posteriores a [actualizado] con el
     * mismo texto normalizado; manda el último (por fecha y hora). No cambia el avance numérico.
     */
    fun steps(p: Priority, moves: List<Move>, actualizado: LocalDate?): List<StepView> {
        val last = counted(moves, actualizado)
            .filter { it.prioridad == p.id && it.kind == MoveKind.PASO && it.nota != null && it.hecho != null }
            .withIndex().sortedWith(compareBy({ it.value.at }, { it.index })).map { it.value }
            .associate { Step.key(it.nota!!) to it.hecho!! }
        return p.detalle.map { StepView(it.texto, last[it.key] ?: it.hecho, it.key, it.descripcion, it.asunto, it.mensaje) }
    }

    private val PLACEHOLDER = Regex("\\[[^\\[\\]\\n]*\\S[^\\[\\]\\n]*\\]")

    /** Huecos por completar del mensaje: el texto entre corchetes ("[día]"). Los corchetes vacíos no cuentan. */
    fun placeholders(mensaje: String?): List<String> =
        mensaje?.let { m -> PLACEHOLDER.findAll(m).map { it.value }.toList() }.orEmpty()

    fun hasPlaceholders(mensaje: String?): Boolean = placeholders(mensaje).isNotEmpty()

    /** El primer paso pendiente (en el orden de la nota) que trae mensaje; se muestra en la tarjeta principal. */
    fun firstPendingWithMessage(v: PriorityView): StepView? = v.pasos.firstOrNull { !it.hecho && it.mensaje != null }

    /** Para mostrar: pendientes en su orden y los hechos al final. */
    fun stepsForDisplay(steps: List<StepView>): List<StepView> = steps.filter { !it.hecho } + steps.filter { it.hecho }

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
        val withSteps = data?.let { d -> PrioritiesLogic.views(d, moves, today).filter { it.pasos.isNotEmpty() } }.orEmpty()
        if (withSteps.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## Pasos")
            sb.appendLine()
            withSteps.forEach { v ->
                sb.appendLine("- **${v.p.titulo}** (${v.p.id}): ${v.pasosHechos} de ${v.pasos.size}")
                v.pasos.forEach { st -> sb.appendLine("    - [${if (st.hecho) "x" else " "}] ${st.texto.replace('\n', ' ')}") }
            }
        }
        sb.appendLine()
        sb.appendLine("## Historial")
        sb.appendLine()
        sb.appendLine("| Fecha y hora | id | Movimiento | Nota | Paso |")
        sb.appendLine("|---|---|---|---|---|")
        moves.sortedWith(compareByDescending<Move> { it.at }.thenBy { it.id }).forEach { m ->
            val paso = when (m.hecho) { true -> "hecho"; false -> "no hecho"; null -> "" }
            sb.appendLine("| ${m.at.format(STAMP)} | ${cell(m.prioridad)} | ${m.label} | ${cell(m.nota ?: "")} | $paso |")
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
