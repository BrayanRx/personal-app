package pe.aura.wallpaper.mind

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Respuesta a un reto: texto por id de campo (más la fecha de envío). */
data class Answer(val values: Map<String, String> = emptyMap(), val enviado: String? = null) {

    operator fun get(field: String): String = values[field].orEmpty()

    val isEmpty: Boolean get() = values.values.all { it.isBlank() }

    /** ¿Están todos los [fields] con texto? */
    fun isComplete(fields: List<Field>): Boolean = fields.isNotEmpty() && fields.all { this[it.id].isNotBlank() }

    fun with(field: String, value: String): Answer = copy(values = values + (field to value))

    /** Solo los campos del formulario, sin espacios sobrantes. */
    fun trimmed(fields: List<Field>): Answer = copy(values = fields.associate { it.id to this[it.id].trim() })

    /** Pares (etiqueta, texto) para mostrar: primero los campos del ejercicio, luego cualquier otro que traiga. */
    fun display(fields: List<Field>): List<Pair<String, String>> {
        val known = fields.map { it.id }
        val extra = values.keys.filter { it !in known }.sorted()
        return (fields.map { it.etiqueta to this[it.id] } +
            extra.map { (if (it == FREE_TEXT) "Respuesta" else MindLogic.axisLabel(it)) to this[it] })
            .filter { it.second.isNotBlank() }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        values.forEach { (k, v) -> put(k, v) }
        enviado?.let { put("enviado", it) }
    }

    companion object {
        /** Clave de una respuesta que llegó como texto suelto. */
        const val FREE_TEXT = "texto"

        /** Los seis campos de la v0.10 (ejercicios que no traen "campos"). */
        val BUSINESS_FIELDS = listOf(
            Field("cliente", "Cliente"),
            Field("numeros", "Cómo cobras + números"),
            Field("momento", "Por qué ahora"),
            Field("ventaja", "Tu ventaja"),
            Field("riesgo", "Qué lo mataría"),
            Field("prueba", "Prueba barata"),
        )

        fun fromJson(o: JSONObject): Answer {
            val values = o.keys().asSequence().filter { it != "enviado" }.mapNotNull { k ->
                (o.opt(k) as? String)?.let { (if (k == "números") "numeros" else k) to it }
            }.toMap()
            return Answer(values, o.optString("enviado", "").takeIf { it.isNotBlank() })
        }
    }
}

/**
 * La nota "Mente — respuestas desde Aura". Aura reescribe solo su primer bloque ```json:
 * `{ "version": 1, "respuestas": { "<idEjercicio>": { "<idReto>": { "<idCampo>": "…", "enviado": "…" } } } }`
 * y conserva el resto del texto y las demás respuestas. El formato plano de la v0.10
 * (`{ "<idReto>": {…} }`) se lee como de "retos-negocio" y se migra al escribir.
 */
object AnswersNote {
    const val MARKER = "Mente — respuestas desde Aura"
    const val DEFAULT_NAME = "$MARKER.md"
    /** Ejercicio al que se asignan las respuestas del formato viejo. */
    const val LEGACY_EXERCISE = MindState.BUSINESS_ID

    /** ¿Es la nota de respuestas? Tolera guion normal o largo y mayúsculas. */
    fun matches(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".md") && n.contains("mente") && n.contains("respuestas") && n.contains("aura")
    }

    private val FENCE = Regex("""^\s*```\s*([\w-]*)\s*$""")

    /** Respuestas de la nota por ejercicio y reto (vacío si no hay bloque o el JSON es inválido). */
    fun parse(note: String?): Map<String, Map<String, Answer>> {
        val text = note.orEmpty()
        val root = block(text)?.let { (s, e) -> runCatching { JSONObject(text.lines().subList(s + 1, e).joinToString("\n")) }.getOrNull() }
            ?: return emptyMap()
        val nested = normalize(root.optJSONObject("respuestas") ?: return emptyMap())
        return nested.keys().asSequence().associateWith { ex ->
            val m = nested.getJSONObject(ex)
            m.keys().asSequence().mapNotNull { id -> m.optJSONObject(id)?.let { id to Answer.fromJson(it) } }.toMap()
        }
    }

    /** ¿Es una respuesta (valores de texto) y no un grupo de respuestas de un ejercicio? */
    private fun isAnswer(o: JSONObject): Boolean {
        val keys = o.keys().asSequence().toList()
        return keys.isNotEmpty() && keys.none { o.opt(it) is JSONObject }
    }

    /** Pasa el formato plano al anidado (sin pisar respuestas que ya estén en el anidado). */
    private fun normalize(respuestas: JSONObject): JSONObject {
        val out = JSONObject()
        val legacy = JSONObject()
        respuestas.keys().asSequence().toList().forEach { k ->
            val v = respuestas.optJSONObject(k) ?: return@forEach
            if (isAnswer(v)) legacy.put(k, v) else out.put(k, v)
        }
        if (legacy.length() > 0) {
            val group = out.optJSONObject(LEGACY_EXERCISE) ?: JSONObject().also { out.put(LEGACY_EXERCISE, it) }
            legacy.keys().asSequence().toList().forEach { id -> if (!group.has(id)) group.put(id, legacy.get(id)) }
        }
        return out
    }

    /**
     * Devuelve la nota con la respuesta del reto [challengeId] del ejercicio [exerciseId] agregada o reemplazada.
     * Si la nota no tiene bloque json se agrega uno al final; si el JSON es inválido, lanza excepción
     * para no borrar lo que hubiera.
     */
    fun merge(note: String?, exerciseId: String, challengeId: String, answer: Answer): String {
        val text = note.orEmpty()
        val lines = text.lines()
        val range = block(text)
        val root = if (range == null) JSONObject() else JSONObject(lines.subList(range.first + 1, range.second).joinToString("\n").ifBlank { "{}" })
        if (!root.has("version")) root.put("version", 1)
        val respuestas = normalize(root.optJSONObject("respuestas") ?: JSONObject())
        root.put("respuestas", respuestas)
        val group = respuestas.optJSONObject(exerciseId) ?: JSONObject().also { respuestas.put(exerciseId, it) }
        group.put(challengeId, answer.toJson())
        val json = Pretty.write(root, order = listOf("version", "respuestas"))
        return if (range == null) {
            val head = if (text.isBlank()) "# $MARKER\n" else text.trimEnd() + "\n"
            "$head\n```json\n$json\n```\n"
        } else {
            (lines.subList(0, range.first + 1) + json.lines() + lines.subList(range.second, lines.size)).joinToString("\n")
        }
    }

    /** Líneas de apertura y cierre del primer bloque ```json (o null). */
    private fun block(text: String): Pair<Int, Int>? {
        val lines = text.lines()
        lines.forEachIndexed { i, l ->
            if (FENCE.matchEntire(l)?.groupValues?.get(1)?.lowercase() == "json") {
                val end = (i + 1 until lines.size).firstOrNull { FENCE.matchEntire(lines[it])?.groupValues?.get(1) == "" }
                return end?.let { i to it }
            }
        }
        return null
    }
}

/** JSON legible para Obsidian: sangría de 2, sin escapar "/" ni tildes, y orden estable de claves. */
internal object Pretty {
    private val CHILD_ORDER = Answer.BUSINESS_FIELDS.map { it.id }

    fun write(v: Any?, order: List<String> = CHILD_ORDER, indent: String = ""): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            // Orden estable: las claves conocidas primero, luego alfabético y "enviado" al final.
            val keys = v.keys().asSequence().toList().sortedWith(
                compareBy<String>({ if (it == "enviado") 1 else 0 }, { k -> order.indexOf(k).let { if (it < 0) Int.MAX_VALUE else it } }, { it }),
            )
            if (keys.isEmpty()) "{}" else keys.joinToString(",\n", "{\n", "\n$indent}") { k ->
                "$indent  ${quote(k)}: ${write(v.get(k), CHILD_ORDER, "$indent  ")}"
            }
        }
        is JSONArray -> if (v.length() == 0) "[]" else
            (0 until v.length()).joinToString(",\n", "[\n", "\n$indent]") { "$indent  ${write(v.get(it), order, "$indent  ")}" }
        is String -> quote(v)
        else -> v.toString()
    }

    fun quote(s: String): String = buildString {
        append('"')
        s.forEach { c ->
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
            }
        }
        append('"')
    }
}

/**
 * Datos locales de Mente (archivo `mind_local.json`): borradores por reto y respuestas ya enviadas.
 * Sobrevive a cerrar la app; se escribe de forma atómica.
 */
class MindLocal(private val dir: File) {
    private val file get() = File(dir, "mind_local.json")

    private fun load(): JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    private fun save(o: JSONObject) {
        dir.mkdirs()
        val tmp = File(dir, "mind_local.json.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }

    private fun section(name: String): Map<String, Answer> = rawSection(name).mapKeys { (k, _) ->
        // v0.10 guardaba lo enviado por id de reto: eran de "retos-negocio".
        if (name == "sent" && '/' !in k) "${AnswersNote.LEGACY_EXERCISE}/$k" else k
    }

    private fun rawSection(name: String): Map<String, Answer> {
        val s = load().optJSONObject(name) ?: return emptyMap()
        return s.keys().asSequence().mapNotNull { k -> s.optJSONObject(k)?.let { k to Answer.fromJson(it) } }.toMap()
    }

    @Synchronized fun draft(key: String): Answer? = section("drafts")[key]

    @Synchronized fun saveDraft(key: String, answer: Answer) {
        val o = load()
        val d = o.optJSONObject("drafts") ?: JSONObject().also { o.put("drafts", it) }
        if (answer.isEmpty) d.remove(key) else d.put(key, answer.toJson())
        save(o)
    }

    /** Respuestas enviadas desde Aura, por clave "<idEjercicio>/<idReto>". */
    @Synchronized fun sent(): Map<String, Answer> = section("sent")

    /** Registra el envío (clave "<idEjercicio>/<idReto>") y borra su borrador. */
    @Synchronized fun markSent(key: String, answer: Answer) {
        val o = load()
        o.optJSONObject("drafts")?.remove(key)
        val s = o.optJSONObject("sent") ?: JSONObject().also { o.put("sent", it) }
        s.put(key, answer.toJson())
        save(o)
    }
}
