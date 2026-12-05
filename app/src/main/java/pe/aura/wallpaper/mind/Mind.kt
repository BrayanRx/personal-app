package pe.aura.wallpaper.mind

import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class Estado { PENDIENTE, RESPONDIDO, EVALUADO }

data class Challenge(
    val id: String,
    val fecha: LocalDate?,
    val tema: String,
    /** Ruta de la nota dentro de la bóveda. */
    val nota: String?,
    val estado: Estado,
    /** 0–25, o null si aún no se evaluó. */
    val puntaje: Int?,
    /** Eje → 1–5. */
    val ejes: Map<String, Int> = emptyMap(),
)

data class Exercise(
    val id: String,
    val nombre: String,
    val promptNuevo: String?,
    val promptEvaluar: String?,
    val promptPista: String?,
    val dias: Set<DayOfWeek> = emptySet(),
    val hora: LocalTime? = null,
    val retos: List<Challenge> = emptyList(),
)

/** Estado de la nota "Mente — estado" (la escribe Claude; Aura solo la lee). */
data class MindState(val vault: String?, val ejercicios: List<Exercise>) {

    companion object {
        /**
         * Lector tolerante: campos que faltan toman valores por defecto, elementos que no son objetos
         * se ignoran y un "estado" desconocido cuenta como pendiente. Lanza excepción solo si el JSON es inválido.
         */
        fun parse(raw: String): MindState {
            val o = JSONObject(NoteJson.extract(raw).trim())
            val arr = o.optJSONArray("ejercicios") ?: o.optJSONArray("exercises") ?: JSONArray()
            val exercises = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseExercise(it, i) } }
            return MindState(o.str("vault", "boveda", "bóveda"), exercises)
        }

        private fun parseExercise(o: JSONObject, index: Int): Exercise {
            val retos = o.optJSONArray("retos") ?: o.optJSONArray("challenges") ?: JSONArray()
            return Exercise(
                id = o.str("id") ?: "ejercicio-$index",
                nombre = o.str("nombre", "name") ?: "Ejercicio",
                promptNuevo = o.str("promptNuevo", "promptNew"),
                promptEvaluar = o.str("promptEvaluar", "promptEvaluate"),
                promptPista = o.str("promptPista", "promptHint"),
                dias = days(o.opt("dias") ?: o.opt("days")),
                hora = o.str("hora", "time")?.let { runCatching { LocalTime.parse(it.padStart(5, '0')) }.getOrNull() },
                retos = (0 until retos.length()).mapNotNull { j -> retos.optJSONObject(j)?.let { parseChallenge(it, j) } },
            )
        }

        private fun parseChallenge(o: JSONObject, index: Int): Challenge {
            val ejes = o.optJSONObject("ejes") ?: o.optJSONObject("axes")
            return Challenge(
                id = o.str("id") ?: "reto-$index",
                fecha = o.str("fecha", "date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                tema = o.str("tema", "topic") ?: "(sin tema)",
                nota = o.str("nota", "note"),
                estado = when (o.str("estado", "status")?.lowercase()) {
                    "respondido", "answered" -> Estado.RESPONDIDO
                    "evaluado", "evaluated" -> Estado.EVALUADO
                    else -> Estado.PENDIENTE
                },
                puntaje = if (o.has("puntaje") && !o.isNull("puntaje")) o.optInt("puntaje") else
                    if (o.has("score") && !o.isNull("score")) o.optInt("score") else null,
                ejes = ejes?.keys()?.asSequence()?.mapNotNull { k ->
                    ejes.optInt(k, -1).takeIf { it in 1..5 }?.let { k to it }
                }?.toMap() ?: emptyMap(),
            )
        }

        private val DAY_KEYS = listOf("lun", "mar", "mie", "jue", "vie", "sab", "dom")
        private val ALIASES: Map<String, DayOfWeek> = buildMap {
            val es = listOf("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo")
            val en = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
            DayOfWeek.values().forEachIndexed { i, d ->
                put(DAY_KEYS[i], d); put(es[i], d); put(en[i], d); put(en[i].take(3), d); put("${i + 1}", d)
            }
            put("mié", DayOfWeek.WEDNESDAY); put("miércoles", DayOfWeek.WEDNESDAY)
            put("sáb", DayOfWeek.SATURDAY); put("sábado", DayOfWeek.SATURDAY)
        }

        private fun days(v: Any?): Set<DayOfWeek> {
            val tokens = when (v) {
                is JSONArray -> (0 until v.length()).map { v.get(it).toString() }
                is String -> v.split(',', ' ', ';').filter { it.isNotBlank() }
                else -> emptyList()
            }.map { it.trim().lowercase() }
            if (tokens.any { it in setOf("diario", "todos", "daily", "all") }) return DayOfWeek.values().toSet()
            return tokens.mapNotNull { ALIASES[it] }.toSet()
        }

        private fun JSONObject.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) optString(k, "").trim().takeIf { it.isNotEmpty() } else null
        }
    }
}

enum class StepKind { NUEVO, RESPONDER, EVALUAR }

/** Siguiente paso de un ejercicio y el prompt que corresponde. */
data class Step(val kind: StepKind, val prompt: String?, val challenge: Challenge?) {
    val title: String
        get() = when (kind) {
            StepKind.NUEVO -> "Pide un reto nuevo"
            StepKind.RESPONDER -> "Responde el reto: ${challenge?.tema}"
            StepKind.EVALUAR -> "Pide la evaluación"
        }
}

/** Lógica pura de Mente (probada en la JVM). */
object MindLogic {

    /** El reto más reciente: por fecha y, a igual fecha, el que aparece después. */
    fun last(ex: Exercise): Challenge? =
        ex.retos.withIndex().maxWithOrNull(compareBy({ it.value.fecha ?: LocalDate.MIN }, { it.index }))?.value

    /**
     * Sin retos o último evaluado → pedir uno nuevo. Pendiente → responder (salvo que se haya marcado
     * "Ya respondí" en la app). Respondido → pedir la evaluación. La nota manda cuando trae respondido/evaluado.
     */
    fun nextStep(ex: Exercise, answeredLocally: Set<String> = emptySet()): Step {
        val c = last(ex) ?: return Step(StepKind.NUEVO, ex.promptNuevo, null)
        return when (c.estado) {
            Estado.EVALUADO -> Step(StepKind.NUEVO, ex.promptNuevo, c)
            Estado.RESPONDIDO -> Step(StepKind.EVALUAR, ex.promptEvaluar, c)
            Estado.PENDIENTE ->
                if (localKey(ex, c) in answeredLocally) Step(StepKind.EVALUAR, ex.promptEvaluar, c)
                else Step(StepKind.RESPONDER, ex.promptPista, c)
        }
    }

    /** Clave del marcado local "Ya respondí" (ejercicio + reto). */
    fun localKey(ex: Exercise, c: Challenge) = "${ex.id}/${c.id}"

    /** obsidian://open?vault=…&file=… con espacios y tildes codificados (%20, no "+"). */
    fun obsidianUri(vault: String, note: String): String =
        "obsidian://open?vault=${enc(vault)}&file=${enc(note)}"

    private fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8.name()).replace("+", "%20")

    fun scores(ex: Exercise): List<Int> =
        ex.retos.withIndex().filter { it.value.estado == Estado.EVALUADO && it.value.puntaje != null }
            .sortedWith(compareBy({ it.value.fecha ?: LocalDate.MIN }, { it.index }))
            .map { it.value.puntaje!!.coerceIn(0, 25) }

    /** Promedio de los últimos 5 puntajes, redondeado a 0,1. */
    fun averageLast5(ex: Exercise): Double? =
        scores(ex).takeLast(5).takeIf { it.isNotEmpty() }?.let { Math.round(it.average() * 10) / 10.0 }

    fun lastEvaluated(ex: Exercise): Challenge? =
        ex.retos.withIndex().filter { it.value.estado == Estado.EVALUADO }
            .maxWithOrNull(compareBy({ it.value.fecha ?: LocalDate.MIN }, { it.index }))?.value

    /** Eje más bajo del último reto evaluado (en empate, el primero en orden alfabético). */
    fun weakestAxis(ex: Exercise): String? =
        lastEvaluated(ex)?.ejes?.entries?.minWithOrNull(compareBy({ it.value }, { it.key }))?.key

    /**
     * ¿Avisar hoy? Solo los días del ejercicio, no en días con agenda propia y no si ese día ya se
     * pidió o evaluó un reto (hay un reto con esa fecha).
     */
    fun shouldRemind(ex: Exercise, date: LocalDate, customDays: Set<LocalDate>): Boolean =
        ex.hora != null && date.dayOfWeek in ex.dias && date !in customDays && ex.retos.none { it.fecha == date }

    /** Próximo aviso del ejercicio estrictamente después de [now] (busca 8 días). */
    fun nextReminder(ex: Exercise, now: LocalDateTime): LocalDateTime? {
        val h = ex.hora ?: return null
        return (0L..8L).map { now.toLocalDate().plusDays(it) }
            .filter { it.dayOfWeek in ex.dias }
            .map { it.atTime(h) }
            .firstOrNull { it.isAfter(now) }
    }

    /** Texto del recordatorio según el siguiente paso. */
    fun reminderText(ex: Exercise, answeredLocally: Set<String> = emptySet()): String {
        val step = nextStep(ex, answeredLocally)
        return when (step.kind) {
            StepKind.NUEVO -> "Toca ${ex.nombre.lowercase()}: pide uno nuevo"
            StepKind.RESPONDER -> "Tienes un reto sin responder: ${step.challenge?.tema}"
            StepKind.EVALUAR -> "Pide la evaluación de: ${step.challenge?.tema}"
        }
    }
}
