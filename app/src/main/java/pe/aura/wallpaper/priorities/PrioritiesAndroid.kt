package pe.aura.wallpaper.priorities

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.finance.FinanceVault
import java.time.LocalDate

/**
 * Escribe "Prioridades — registro.md" con las reglas de "Finanzas — registro": como máximo una vez por minuto
 * tras cambios, de inmediato al salir de la pantalla y nada si no hay permiso de escritura.
 */
object PrioritiesWriter {
    private const val MIN_INTERVAL_MS = 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var lastWrite = 0L
    @Volatile private var dirty = false

    fun request(context: Context) {
        dirty = true
        val app = context.applicationContext
        synchronized(this) {
            if (job?.isActive == true) return
            job = scope.launch {
                delay((lastWrite + MIN_INTERVAL_MS - System.currentTimeMillis()).coerceAtLeast(0))
                writeNow(app)
            }
        }
    }

    fun flush(context: Context) {
        if (!dirty) return
        val app = context.applicationContext
        synchronized(this) {
            job?.cancel()
            job = scope.launch { writeNow(app) }
        }
    }

    private fun writeNow(context: Context) {
        dirty = false
        lastWrite = System.currentTimeMillis()
        val repo = PrioritiesRepository(context)
        val settings = Settings(context)
        FinanceVault.writeNote(context, PrioritiesLedger.FILE_NAME, PrioritiesLedger.markdown(repo.data(), repo.moves(), LocalDate.now()))
            .onSuccess { settings.prioritiesLedgerError = null }
            .onFailure { settings.prioritiesLedgerError = it.message ?: it.javaClass.simpleName }
    }

    /** Al abrir: suma los movimientos de la nota de registro que no están localmente. */
    fun importFromVault(context: Context): Int {
        val text = FinanceVault.readNote(context, PrioritiesLedger.FILE_NAME) ?: return 0
        return PrioritiesRepository(context).mergeMissing(PrioritiesLedger.parse(text))
    }
}

object PrioritiesStore {
    fun views(context: Context, today: LocalDate = LocalDate.now()): List<PriorityView> {
        val repo = PrioritiesRepository(context)
        val data = repo.data(today) ?: return emptyList()
        return PrioritiesLogic.views(data, repo.moves(), today)
    }

    /** Línea del fondo (null si está apagada o no hay datos). */
    fun wallpaperLine(context: Context): String? {
        if (!Settings(context).prioritiesOnWallpaper) return null
        return PrioritiesLogic.wallpaperLine(views(context))
    }
}
