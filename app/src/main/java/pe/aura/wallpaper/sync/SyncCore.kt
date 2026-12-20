package pe.aura.wallpaper.sync

import pe.aura.wallpaper.data.ActivityRepository
import pe.aura.wallpaper.data.QuoteRepository
import pe.aura.wallpaper.finance.FinanceRepository
import pe.aura.wallpaper.mind.MindRepository

/** Una nota encontrada en la carpeta. [signature] cambia cuando cambia el archivo. */
class NoteFile(val name: String, val signature: String, val read: () -> String)

data class SyncOutcome(
    /** Se guardaron datos nuevos: hay que redibujar. */
    val changed: Boolean,
    val agendaSig: String?,
    val quotesSig: String?,
    /** Cantidades leídas en esta pasada (null = esa nota no se procesó). */
    val activities: Int?,
    val quotes: Int?,
    val errors: List<String>,
)

/**
 * Lógica de sincronización sin dependencias de Android (probable en la JVM).
 * Reglas:
 *  - Solo procesa una nota si su firma cambió (o si [force]).
 *  - La agenda reemplaza las actividades "vault" y conserva las "manual".
 *  - Las frases reemplazan el banco completo.
 *  - Si algo falla, NO toca los datos guardados ni avanza la firma (se reintentará).
 */
object SyncCore {
    const val AGENDA_MARKER = "Rutina diaria"
    const val QUOTES_MARKER = "Frases para la app"
    const val FINANCE_MARKER = "Finanzas del mes"

    const val MIND_MARKER = "Mente — estado"

    /** La nota de Mente: nombre con "Mente" y "estado" (tolera guion normal o largo). */
    fun findMindNote(files: List<NoteFile>): NoteFile? =
        files.filter {
            val n = it.name.lowercase()
            n.endsWith(".md") && n.contains("mente") && n.contains("estado")
        }.minByOrNull { it.name }

    /** Igual que la de finanzas: opcional, solo si cambió y un JSON inválido no toca la copia local. */
    fun runMind(files: List<NoteFile>, repo: MindRepository, prevSig: String?, force: Boolean): FinanceOutcome {
        val note = findMindNote(files) ?: return FinanceOutcome(false, prevSig, null, null)
        if (!force && note.signature == prevSig) return FinanceOutcome(false, prevSig, null, null)
        return runCatching { repo.replace(note.read()) }.fold(
            onSuccess = { FinanceOutcome(true, note.signature, it, null) },
            onFailure = { FinanceOutcome(false, prevSig, null, "Mente: ${describe(it)}") },
        )
    }

    const val PRIORITIES_MARKER = "Prioridades — JSON"

    /** Nombre con "Prioridades" y "JSON" (tolera guion normal o largo); nunca la nota de registro. */
    fun findPrioritiesNote(files: List<NoteFile>): NoteFile? =
        files.filter {
            val n = it.name.lowercase()
            n.endsWith(".md") && n.contains("prioridades") && n.contains("json") && !n.contains("registro")
        }.minByOrNull { it.name }

    /** Nota de prioridades: mismas reglas que finanzas y Mente (opcional, solo si cambió, JSON inválido no toca nada). */
    fun runPriorities(files: List<NoteFile>, repo: pe.aura.wallpaper.priorities.PrioritiesRepository, prevSig: String?, force: Boolean): FinanceOutcome {
        val note = findPrioritiesNote(files) ?: return FinanceOutcome(false, prevSig, null, null)
        if (!force && note.signature == prevSig) return FinanceOutcome(false, prevSig, null, null)
        return runCatching { repo.replace(note.read()) }.fold(
            onSuccess = { FinanceOutcome(true, note.signature, it, null) },
            onFailure = { FinanceOutcome(false, prevSig, null, "Prioridades: ${describe(it)}") },
        )
    }

    data class FinanceOutcome(val changed: Boolean, val sig: String?, val lines: Int?, val error: String?)

    /**
     * Nota de finanzas (opcional: si no existe, no es un error). Mismas reglas que la agenda:
     * solo si cambió, y un JSON inválido no toca el plan guardado.
     */
    fun runFinance(files: List<NoteFile>, repo: FinanceRepository, prevSig: String?, force: Boolean): FinanceOutcome {
        val note = findNote(files, FINANCE_MARKER) ?: return FinanceOutcome(false, prevSig, null, null)
        if (!force && note.signature == prevSig) return FinanceOutcome(false, prevSig, null, null)
        return runCatching { repo.replacePlan(note.read()) }.fold(
            onSuccess = { FinanceOutcome(true, note.signature, it, null) },
            onFailure = { FinanceOutcome(false, prevSig, null, "Finanzas: ${describe(it)}") },
        )
    }

    fun findNote(files: List<NoteFile>, marker: String): NoteFile? =
        files.filter { it.name.endsWith(".md", ignoreCase = true) && it.name.contains(marker, ignoreCase = true) }
            .minByOrNull { it.name }

    fun run(
        files: List<NoteFile>,
        activities: ActivityRepository,
        quotes: QuoteRepository,
        prevAgendaSig: String?,
        prevQuotesSig: String?,
        force: Boolean,
    ): SyncOutcome {
        val errors = mutableListOf<String>()
        var changed = false
        var agendaSig = prevAgendaSig
        var quotesSig = prevQuotesSig
        var activityCount: Int? = null
        var quoteCount: Int? = null

        val agenda = findNote(files, AGENDA_MARKER)
        if (agenda == null) {
            errors += "No encontré la nota de agenda (nombre con «$AGENDA_MARKER»)."
        } else if (force || agenda.signature != prevAgendaSig) {
            runCatching { activities.replaceVault(agenda.read()) }
                .onSuccess { activityCount = it; agendaSig = agenda.signature; changed = true }
                .onFailure { errors += "Agenda: ${describe(it)}" }
        }

        val bank = findNote(files, QUOTES_MARKER)
        if (bank == null) {
            errors += "No encontré la nota de frases (nombre con «$QUOTES_MARKER»)."
        } else if (force || bank.signature != prevQuotesSig) {
            runCatching { quotes.replaceAll(bank.read()) }
                .onSuccess { quoteCount = it; quotesSig = bank.signature; changed = true }
                .onFailure { errors += "Frases: ${describe(it)}" }
        }

        return SyncOutcome(changed, agendaSig, quotesSig, activityCount, quoteCount, errors)
    }

    private fun describe(t: Throwable): String = when (t) {
        is org.json.JSONException -> "JSON inválido (${t.message?.take(80)})"
        else -> t.message?.take(120) ?: t.javaClass.simpleName
    }
}
