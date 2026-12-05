package pe.aura.wallpaper.mind

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Respuesta a un reto de negocio: seis campos (más [texto] si la nota trae la respuesta como texto suelto). */
data class Answer(
    val cliente: String = "",
    val numeros: String = "",
    val momento: String = "",
    val ventaja: String = "",
    val riesgo: String = "",
    val prueba: String = "",
    /** ISO-8601 con zona; solo en respuestas enviadas. */
    val enviado: String? = null,
    val texto: String? = null,
) {
    val fields: List<String> get() = listOf(cliente, numeros, momento, ventaja, riesgo, prueba)
    val isEmpty: Boolean get() = fields.all { it.isBlank() } && texto.isNullOrBlank()
    val isComplete: Boolean get() = fields.all { it.isNotBlank() }

    fun with(index: Int, value: String): Answer = when (index) {
        0 -> copy(cliente = value)
        1 -> copy(numeros = value)
        2 -> copy(momento = value)
        3 -> copy(ventaja = value)
        4 -> copy(riesgo = value)
        else -> copy(prueba = value)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        KEYS.zip(fields).forEach { (k, v) -> put(k, v) }
        enviado?.let { put("enviado", it) }
    }

    companion object {
        val KEYS = listOf("cliente", "numeros", "momento", "ventaja", "riesgo", "prueba")
        val LABELS = listOf("Cliente", "Cómo cobras + números", "Por qué ahora", "Tu ventaja", "Qué lo mataría", "Prueba barata")

        fun fromJson(o: JSONObject): Answer {
            fun s(vararg k: String) = k.firstNotNullOfOrNull { key -> o.optString(key, "").takeIf { it.isNotBlank() } } ?: ""
            return Answer(
                cliente = s("cliente"),
                numeros = s("numeros", "números"),
                momento = s("momento"),
                ventaja = s("ventaja"),
                riesgo = s("riesgo"),
                prueba = s("prueba"),
                enviado = o.optString("enviado", "").takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * La nota "Mente — respuestas desde Aura": Aura reescribe solo su primer bloque ```json
 * (`{ "version": 1, "respuestas": { "<idReto>": {…} } }`) y conserva el resto del texto y las demás respuestas.
 */
object AnswersNote {
    const val MARKER = "Mente — respuestas desde Aura"
    const val DEFAULT_NAME = "$MARKER.md"

    /** ¿Es la nota de respuestas? Tolera guion normal o largo y mayúsculas. */
    fun matches(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".md") && n.contains("mente") && n.contains("respuestas") && n.contains("aura")
    }

    private val FENCE = Regex("""^\s*```\s*([\w-]*)\s*$""")

    /** Respuestas guardadas en la nota (vacío si no hay bloque o el JSON es inválido). */
    fun parse(note: String?): Map<String, Answer> {
        val root = block(note.orEmpty())?.let { (s, e) -> runCatching { JSONObject(note!!.lines().subList(s + 1, e).joinToString("\n")) }.getOrNull() }
            ?: return emptyMap()
        val r = root.optJSONObject("respuestas") ?: return emptyMap()
        return r.keys().asSequence().mapNotNull { k -> r.optJSONObject(k)?.let { k to Answer.fromJson(it) } }.toMap()
    }

    /**
     * Devuelve la nota con la respuesta [id] agregada o reemplazada. Si la nota no tiene bloque json (o es inválido)
     * se agrega uno al final; si el JSON es inválido, lanza excepción para no borrar lo que hubiera.
     */
    fun merge(note: String?, id: String, answer: Answer): String {
        val text = note.orEmpty()
        val lines = text.lines()
        val range = block(text)
        val root = if (range == null) JSONObject() else JSONObject(lines.subList(range.first + 1, range.second).joinToString("\n").ifBlank { "{}" })
        if (!root.has("version")) root.put("version", 1)
        val respuestas = root.optJSONObject("respuestas") ?: JSONObject().also { root.put("respuestas", it) }
        respuestas.put(id, answer.toJson())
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
    fun write(v: Any?, order: List<String> = Answer.KEYS + "enviado", indent: String = ""): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = v.keys().asSequence().toList().sortedWith(compareBy({ k -> order.indexOf(k).let { if (it < 0) Int.MAX_VALUE else it } }))
            if (keys.isEmpty()) "{}" else keys.joinToString(",\n", "{\n", "\n$indent}") { k ->
                "$indent  ${quote(k)}: ${write(v.get(k), Answer.KEYS + "enviado", "$indent  ")}"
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

    private fun section(name: String): Map<String, Answer> {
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

    /** Respuestas enviadas desde Aura, por id de reto. */
    @Synchronized fun sent(): Map<String, Answer> = section("sent")

    /** Registra el envío y borra el borrador. */
    @Synchronized fun markSent(key: String, id: String, answer: Answer) {
        val o = load()
        o.optJSONObject("drafts")?.remove(key)
        val s = o.optJSONObject("sent") ?: JSONObject().also { o.put("sent", it) }
        s.put(id, answer.toJson())
        save(o)
    }
}
