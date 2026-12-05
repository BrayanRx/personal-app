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
    /** Contexto del reto (texto largo). */
    val tendencia: String? = null,
    /** Pregunta guía. */
    val pregunta: String? = null,
    /** Respuesta tal como la registró Claude en la nota (null = aún no está en la nota). */
    val respuesta: Answer? = null,
    val evaluacion: Evaluation? = null,
)

/** Evaluación de un reto: versión corregida/realista, motivo por eje y consejo para la próxima. */
data class Evaluation(val version: String?, val motivos: Map<String, String>, val proxima: String?) {
    /** Nombre viejo de [version]. */
    val realista: String? get() = version
}

/** Eje de la rúbrica (cada uno 1–5). */
data class Axis(val id: String, val nombre: String)

/** Campo del formulario de respuesta. */
data class Field(val id: String, val etiqueta: String, val lineas: Int = 3)

/** Frase del banco (p. ej. inglés → español). */
data class Phrase(val en: String, val es: String, val fecha: LocalDate?)

enum class Origin { RETO, REGISTRO, CLAUDE, OTRO }

/** Un modelo de negocio del ranking ("mejoresModelos"). */
data class BusinessModel(
    val titulo: String,
    val origen: Origin,
    val fecha: LocalDate?,
    val puntaje: Int?,
    val ejes: Map<String, Int>,
    val rubros: List<String>,
    val resumen: String?,
    /** Ruta de la nota propia del modelo. */
    val nota: String?,
    /** Ruta de la nota de origen (reto o registro). */
    val fuente: String? = null,
    val motivos: Map<String, String> = emptyMap(),
    val version: String? = null,
    val prueba: String? = null,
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
    /** Subcarpeta en la bóveda ("Mente/Inglés"). */
    val carpeta: String? = null,
    val seccionRespuesta: String = "Mi respuesta",
    val seccionEvaluacion: String = "Evaluación",
    val etiquetaVersion: String = "Versión realista",
    val ejes: List<Axis> = emptyList(),
    val campos: List<Field> = emptyList(),
    val frases: List<Phrase> = emptyList(),
) {
    /** Campos del formulario: los del ejercicio o, si no trae, los seis de negocio (compatibilidad). */
    val fields: List<Field> get() = campos.ifEmpty { Answer.BUSINESS_FIELDS }

    /** Nombre del eje: el de "ejes" o, si falta, la etiqueta con tildes repuestas. */
    fun axisName(id: String): String = ejes.firstOrNull { it.id == id }?.nombre ?: MindLogic.axisLabel(id)

    /** Puntaje máximo: 5 por eje declarado; sin ejes (o con 5 o más), 25. */
    val maxScore: Int get() = if (ejes.size in 1..4) ejes.size * 5 else 25
}

/** Estado de la nota "Mente — estado" (la escribe Claude; Aura solo la lee). */
data class MindState(
    val vault: String?,
    val ejercicios: List<Exercise>,
    val mejoresModelos: List<BusinessModel> = emptyList(),
    /** Carpeta de Mente dentro de la bóveda ("Mente"): prefijo que se quita al resolver rutas. */
    val carpetaMente: String? = null,
) {
    fun exercise(id: String?): Exercise? = ejercicios.firstOrNull { it.id == id }

    /** Los mejores modelos pertenecen a "retos-negocio" (o al primer ejercicio si ninguno tiene ese id). */
    fun modelsFor(ex: Exercise): List<BusinessModel> {
        val owner = exercise(BUSINESS_ID) ?: ejercicios.firstOrNull()
        return if (owner?.id == ex.id) mejoresModelos else emptyList()
    }

    companion object {
        /**
         * Lector tolerante: campos que faltan toman valores por defecto, elementos que no son objetos
         * se ignoran y un "estado" desconocido cuenta como pendiente. Lanza excepción solo si el JSON es inválido.
         */
        fun parse(raw: String): MindState {
            val o = JSONObject(NoteJson.extract(raw).trim())
            val arr = o.optJSONArray("ejercicios") ?: o.optJSONArray("exercises") ?: JSONArray()
            val exercises = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseExercise(it, i) } }
            val models = o.optJSONArray("mejoresModelos") ?: o.optJSONArray("bestModels") ?: JSONArray()
            return MindState(
                o.str("vault", "boveda", "bóveda"),
                exercises,
                (0 until models.length()).mapNotNull { i -> models.optJSONObject(i)?.let(::parseModel) },
                o.str("carpetaMente", "mindFolder"),
            )
        }

        const val BUSINESS_ID = "retos-negocio"

        private fun objects(a: JSONArray?): List<JSONObject> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

        private fun reasons(o: JSONObject?): Map<String, String> =
            o?.keys()?.asSequence()?.mapNotNull { k -> o.str(k)?.let { k to it } }?.toMap() ?: emptyMap()

        private fun parseModel(o: JSONObject) = BusinessModel(
            titulo = o.str("titulo", "title") ?: "(sin título)",
            origen = when (o.str("origen", "origin")?.lowercase()) {
                "reto" -> Origin.RETO
                "registro" -> Origin.REGISTRO
                "claude" -> Origin.CLAUDE
                else -> Origin.OTRO
            },
            fecha = o.str("fecha", "date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            puntaje = o.int("puntaje", "score"),
            ejes = axes(o.optJSONObject("ejes") ?: o.optJSONObject("axes")),
            rubros = strings(o.opt("rubros") ?: o.opt("sectors")),
            resumen = o.str("resumen", "summary"),
            nota = o.str("nota", "note"),
            fuente = o.str("fuente", "source"),
            motivos = reasons(o.optJSONObject("motivos")),
            version = o.str("version", "realista"),
            prueba = o.str("prueba", "test"),
        )

        private fun axes(o: JSONObject?): Map<String, Int> =
            o?.keys()?.asSequence()?.mapNotNull { k -> o.optInt(k, -1).takeIf { it in 1..5 }?.let { k to it } }?.toMap()
                ?: emptyMap()

        private fun strings(v: Any?): List<String> = when (v) {
            is JSONArray -> (0 until v.length()).mapNotNull { (v.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
            is String -> v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }.distinct()

        private fun JSONObject.int(vararg keys: String): Int? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) (opt(k) as? Number)?.toInt() ?: optString(k).trim().toIntOrNull() else null
        }

        private fun parseEvaluation(o: JSONObject?): Evaluation? {
            o ?: return null
            val motivos = o.optJSONObject("motivos") ?: o.optJSONObject("reasons")
            val ev = Evaluation(
                version = o.str("version", "versión", "realista", "realistic"),
                motivos = reasons(motivos),
                proxima = o.str("proxima", "próxima", "next"),
            )
            return ev.takeIf { it.version != null || it.motivos.isNotEmpty() || it.proxima != null }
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
                carpeta = o.str("carpeta", "folder"),
                seccionRespuesta = o.str("seccionRespuesta") ?: "Mi respuesta",
                seccionEvaluacion = o.str("seccionEvaluacion") ?: "Evaluación",
                etiquetaVersion = o.str("etiquetaVersion") ?: "Versión realista",
                ejes = objects(o.optJSONArray("ejes")).mapNotNull { a ->
                    a.str("id")?.let { id -> Axis(id, a.str("nombre", "name") ?: MindLogic.axisLabel(id)) }
                }.distinctBy { it.id },
                campos = objects(o.optJSONArray("campos")).mapNotNull { f ->
                    f.str("id")?.let { id ->
                        Field(id, f.str("etiqueta", "label", "nombre") ?: id, f.int("lineas", "lines")?.coerceIn(1, 30) ?: 3)
                    }
                }.distinctBy { it.id },
                frases = objects(o.optJSONArray("frases")).mapNotNull { f ->
                    val en = f.str("en"); val es = f.str("es")
                    if (en == null && es == null) null
                    else Phrase(en.orEmpty(), es.orEmpty(), f.str("fecha")?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
                },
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
                puntaje = o.int("puntaje", "score"),
                ejes = axes(ejes),
                tendencia = o.str("tendencia", "trend"),
                pregunta = o.str("pregunta", "question"),
                respuesta = when (val r = o.opt("respuesta") ?: o.opt("answer")) {
                    is JSONObject -> Answer.fromJson(r).takeIf { !it.isEmpty }
                    is String -> r.trim().takeIf(String::isNotEmpty)?.let { Answer(mapOf(Answer.FREE_TEXT to it)) }
                    else -> null
                },
                evaluacion = parseEvaluation(o.optJSONObject("evaluacion") ?: o.optJSONObject("evaluación") ?: o.optJSONObject("evaluation")),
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
    fun weakestAxis(ex: Exercise): String? = lastEvaluated(ex)?.let(::weakestOf)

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

    // ---------- v0.10: el ciclo completo dentro de Aura ----------

    /**
     * Vista de un reto: la nota manda cuando trae respondido/evaluado; un pendiente que ya se envió
     * (o se marcó) desde la app se ve como respondido.
     */
    fun view(ex: Exercise, c: Challenge, answeredLocally: Set<String>): Estado = when (c.estado) {
        Estado.PENDIENTE -> if (localKey(ex, c) in answeredLocally) Estado.RESPONDIDO else Estado.PENDIENTE
        else -> c.estado
    }

    /** La respuesta a mostrar: la de la nota de estado y, si aún no llegó, la que se envió desde Aura. */
    fun answerFor(ex: Exercise, c: Challenge, sentLocally: Map<String, Answer>): Answer? =
        c.respuesta ?: sentLocally[localKey(ex, c)]

    /** Retos evaluados con puntaje, del más antiguo al más reciente (lo que dibuja el gráfico). */
    fun evaluated(ex: Exercise): List<Challenge> =
        ex.retos.withIndex().filter { it.value.estado == Estado.EVALUADO && it.value.puntaje != null }
            .sortedWith(compareBy({ it.value.fecha ?: LocalDate.MIN }, { it.index }))
            .map { it.value }

    /** Retos anteriores al actual, del más reciente al más antiguo. */
    fun history(ex: Exercise): List<Challenge> {
        val current = last(ex) ?: return emptyList()
        return ex.retos.withIndex().filter { it.value !== current }
            .sortedWith(compareByDescending<IndexedValue<Challenge>> { it.value.fecha ?: LocalDate.MIN }.thenByDescending { it.index })
            .map { it.value }
    }

    /** Eje más bajo de un reto (en empate, el primero en orden alfabético). */
    fun weakestOf(c: Challenge): String? = c.ejes.entries.minWithOrNull(compareBy({ it.value }, { it.key }))?.key

    /** "Para la próxima" de un reto evaluado: el consejo de la evaluación o, si no trae, el nombre de su eje más bajo. */
    fun tipFor(ex: Exercise, c: Challenge): String? = c.evaluacion?.proxima ?: weakestOf(c)?.let(ex::axisName)

    /** Fila de la rúbrica: eje, nombre a mostrar, puntaje 1–5 (o null) y motivo. */
    data class RubricRow(val id: String, val nombre: String, val puntaje: Int?, val motivo: String?)

    /** Rúbrica: primero los ejes declarados por el ejercicio (en su orden), luego otros que traiga el reto. */
    fun rubric(ex: Exercise, scores: Map<String, Int>, motivos: Map<String, String>): List<RubricRow> {
        val declared = ex.ejes.map { it.id }
        val extra = (scores.keys + motivos.keys).filter { it !in declared }.toSortedSet()
        return (declared.filter { it in scores || it in motivos } + extra)
            .map { RubricRow(it, ex.axisName(it), scores[it], motivos[it]) }
    }

    fun rubric(ex: Exercise, c: Challenge) = rubric(ex, c.ejes, c.evaluacion?.motivos.orEmpty())

    fun rubric(ex: Exercise, m: BusinessModel) = rubric(ex, m.ejes, m.motivos)

    private val ACCENTS = mapOf(
        "numeros" to "números", "economia" to "economía", "logica" to "lógica", "ejecucion" to "ejecución",
        "validacion" to "validación", "traccion" to "tracción", "diferenciacion" to "diferenciación",
        "metricas" to "métricas", "metrica" to "métrica", "unico" to "único", "articulacion" to "articulación",
    )

    /** Nombre de eje para mostrar: repone tildes comunes ("numeros" → "números"). */
    fun axisLabel(axis: String): String =
        axis.split(' ').joinToString(" ") { w -> ACCENTS[w.lowercase()]?.let { if (w[0].isUpperCase()) it.replaceFirstChar(Char::uppercase) else it } ?: w }

    fun originLabel(o: Origin): String = when (o) {
        Origin.RETO -> "Reto"
        Origin.REGISTRO -> "Tu idea"
        Origin.CLAUDE -> "Idea de Claude"
        Origin.OTRO -> "Otro"
    }

    /** Rubros del ranking, en orden de aparición y sin repetir (sin distinguir mayúsculas). */
    fun rubros(models: List<BusinessModel>): List<String> =
        models.flatMap { it.rubros }.distinctBy { it.lowercase() }

    /** Ranking: filtra por rubro (null = todos) y ordena por puntaje descendente; sin puntaje al final. */
    fun rank(models: List<BusinessModel>, rubro: String?): List<BusinessModel> =
        models.filter { rubro == null || it.rubros.any { r -> r.equals(rubro, ignoreCase = true) } }
            .sortedByDescending { it.puntaje ?: -1 }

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
