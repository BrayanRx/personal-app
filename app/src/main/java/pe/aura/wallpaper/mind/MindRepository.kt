package pe.aura.wallpaper.mind

import android.content.Context
import java.io.File

/** Copia local de la nota "Mente — estado" (solo lectura: la nota la escribe Claude). */
class MindRepository(private val dir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val file get() = File(dir, "mind_state.json")

    fun state(): MindState? = if (file.exists()) runCatching { MindState.parse(file.readText()) }.getOrNull() else null

    /** Reemplaza la copia local. Lanza excepción (sin tocar nada) si el JSON es inválido. */
    fun replace(raw: String): Int {
        val parsed = MindState.parse(raw)
        dir.mkdirs()
        val tmp = File(dir, "mind_state.json.tmp")
        tmp.writeText(pe.aura.wallpaper.data.NoteJson.extract(raw).trim())
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText()); tmp.delete()
        }
        return parsed.ejercicios.size
    }
}
