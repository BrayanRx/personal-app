package pe.aura.wallpaper.finance

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Caprichos registrados (whims.json, todos los meses). Los borrados quedan como "borrados" para que la nota
 * de la bóveda no los reviva al leerla.
 */
class WhimRepository(private val dir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val file get() = File(dir, "whims.json")

    private data class Data(val whims: List<Whim>, val deleted: Set<String>)

    private fun load(): Data = runCatching {
        val o = JSONObject(file.readText())
        val a = o.optJSONArray("caprichos") ?: JSONArray()
        val d = o.optJSONArray("borrados") ?: JSONArray()
        Data((0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Whim::parse) }, (0 until d.length()).map { d.getString(it) }.toSet())
    }.getOrElse { Data(emptyList(), emptySet()) }

    private fun save(data: Data) {
        dir.mkdirs()
        val tmp = File(dir, "whims.json.tmp")
        tmp.writeText(
            JSONObject().put("caprichos", JSONArray(data.whims.map { it.toJson() })).put("borrados", JSONArray(data.deleted.sorted())).toString(),
        )
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }

    @Synchronized fun all(): List<Whim> = load().whims

    /** Agrega o reemplaza (por id). */
    @Synchronized fun upsert(w: Whim) {
        val d = load()
        save(d.copy(whims = d.whims.filter { it.id != w.id } + w))
    }

    @Synchronized fun delete(id: String) {
        val d = load()
        save(Data(d.whims.filter { it.id != id }, d.deleted + id))
    }

    /** Suma los registros de la nota que no están localmente (ni fueron borrados). @return cuántos se agregaron. */
    @Synchronized fun mergeMissing(fromVault: List<Whim>): Int {
        val d = load()
        val known = d.whims.map { it.id }.toSet() + d.deleted
        val add = fromVault.filter { it.id !in known }.distinctBy { it.id }
        if (add.isNotEmpty()) save(d.copy(whims = d.whims + add))
        return add.size
    }
}
