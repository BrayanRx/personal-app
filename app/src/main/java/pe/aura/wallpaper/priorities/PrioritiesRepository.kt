package pe.aura.wallpaper.priorities

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import java.io.File
import java.time.LocalDate

/**
 * Copia local de la nota "Prioridades — JSON" (priorities.json, solo lectura) y movimientos registrados en la app
 * (priority_moves.json).
 */
class PrioritiesRepository(private val dir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val dataFile get() = File(dir, "priorities.json")
    private val movesFile get() = File(dir, "priority_moves.json")

    fun data(today: LocalDate = LocalDate.now()): PrioritiesData? =
        if (dataFile.exists()) runCatching { PrioritiesData.parse(dataFile.readText(), today) }.getOrNull() else null

    /** Reemplaza la copia local. Lanza excepción (sin tocar nada) si el JSON es inválido. @return compromisos leídos. */
    fun replace(raw: String): Int {
        val parsed = PrioritiesData.parse(raw, LocalDate.now())
        write(dataFile, NoteJson.extract(raw).trim())
        return parsed.prioridades.size
    }

    @Synchronized fun moves(): List<Move> = runCatching {
        val a = JSONObject(movesFile.readText()).optJSONArray("movimientos") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Move::parse) }
    }.getOrDefault(emptyList())

    @Synchronized fun add(m: Move) = saveMoves(moves() + m)

    /** Suma los movimientos de la nota de registro que no están localmente. @return cuántos se agregaron. */
    @Synchronized fun mergeMissing(fromVault: List<Move>): Int {
        val current = moves()
        val known = current.map { it.id }.toSet()
        val add = fromVault.filter { it.id !in known }.distinctBy { it.id }
        if (add.isNotEmpty()) saveMoves(current + add)
        return add.size
    }

    private fun saveMoves(list: List<Move>) =
        write(movesFile, JSONObject().put("movimientos", JSONArray(list.map { it.toJson() })).toString())

    private fun write(file: File, text: String) {
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }
}
