package pe.aura.wallpaper.finance

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pe.aura.wallpaper.data.Settings

/** Lee y escribe la nota de registro en la carpeta de la bóveda (SAF). */
object FinanceVault {

    private fun tree(context: Context): Uri? = Settings(context).syncTreeUri?.let(Uri::parse)

    fun hasFolder(context: Context) = tree(context) != null

    /** ¿El permiso guardado sobre la carpeta incluye escritura? */
    fun canWrite(context: Context): Boolean {
        val t = tree(context) ?: return false
        return context.contentResolver.persistedUriPermissions.any { it.uri == t && it.isWritePermission }
    }

    private fun findChild(context: Context, tree: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }

    /** Escribe (o crea) "Finanzas — registro AAAA-MM.md". Nunca toca la nota del plan. */
    fun write(context: Context, plan: FinancePlan, state: FinanceState): Result<Unit> =
        writeNote(context, FinanceLedger.fileName(plan), FinanceLedger.markdown(plan, state))

    /**
     * Escribe (o crea) la nota [name] en la carpeta sincronizada con [text]. Sin carpeta o sin permiso de
     * escritura falla sin tocar nada.
     */
    fun writeNote(context: Context, name: String, text: String): Result<Unit> = runCatching {
        val t = tree(context) ?: error("Elige la carpeta de tu bóveda en Fondo → Sincronización.")
        if (!canWrite(context)) throw SecurityException("Aura solo tiene permiso de lectura en la carpeta.")
        val cr = context.contentResolver
        val doc = findChild(context, t, name)
            ?: DocumentsContract.createDocument(
                cr, DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t)),
                // octet-stream: el proveedor respeta el nombre tal cual (con ".md").
                "application/octet-stream", name,
            )
            ?: error("No se pudo crear la nota «$name».")
        val out = cr.openOutputStream(doc, "wt") ?: error("No se pudo abrir la nota «$name».")
        out.bufferedWriter().use { it.write(text) }
    }

    /** Texto de la nota [name] de la carpeta sincronizada (null si no existe o no se puede leer). */
    fun readNote(context: Context, name: String): String? = runCatching {
        val t = tree(context) ?: return null
        val doc = findChild(context, t, name) ?: return null
        context.contentResolver.openInputStream(doc)?.bufferedReader()?.use { it.readText() }
    }.getOrNull()

    /** Estado guardado en el registro de la bóveda (null si no existe o no se puede leer). */
    fun read(context: Context, plan: FinancePlan): FinanceState? =
        readNote(context, FinanceLedger.fileName(plan))?.let(FinanceLedger::parseState)
}

/**
 * Reescribe el registro como máximo una vez por minuto tras cambios ([request]) y de inmediato
 * al salir de la pantalla ([flush]). Siempre escribe el estado más reciente guardado.
 */
object LedgerWriter {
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
        val repo = FinanceRepository(context)
        val settings = Settings(context)
        val plan = repo.plan(settings.financeWeekMode) ?: return
        val state = repo.state(plan) ?: return
        dirty = false
        lastWrite = System.currentTimeMillis()
        FinanceVault.write(context, plan, state)
            .onSuccess { settings.financeLedgerStatus(lastWrite, null) }
            .onFailure { settings.financeLedgerStatus(lastWrite, it.message ?: it.javaClass.simpleName) }
    }
}

/**
 * Notas "Caprichos — registro AAAA-MM.md": mismas reglas que [LedgerWriter] (como máximo una vez por minuto
 * tras cambios, de inmediato al salir de la pantalla y nada si no hay permiso de escritura).
 */
object WhimWriter {
    private const val MIN_INTERVAL_MS = 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var lastWrite = 0L
    private val dirty = java.util.Collections.synchronizedSet(mutableSetOf<java.time.YearMonth>())

    /** Marca [months] para reescribir sus notas. */
    fun request(context: Context, vararg months: java.time.YearMonth) {
        dirty += months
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
        if (dirty.isEmpty()) return
        val app = context.applicationContext
        synchronized(this) {
            job?.cancel()
            job = scope.launch { writeNow(app) }
        }
    }

    private fun writeNow(context: Context) {
        val months = synchronized(dirty) { dirty.toList().also { dirty.clear() } }
        if (months.isEmpty()) return
        val cfg = FinanceRepository(context).plan()?.caprichos ?: WhimConfig()
        val all = WhimRepository(context).all()
        lastWrite = System.currentTimeMillis()
        val settings = Settings(context)
        months.forEach { m ->
            FinanceVault.writeNote(context, WhimLedger.fileName(m), WhimLedger.markdown(m, all, cfg, lastWrite))
                .onSuccess { settings.whimLedgerStatus(lastWrite, null) }
                .onFailure { settings.whimLedgerStatus(lastWrite, it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Al abrir: suma los registros de la nota del mes que no están localmente. @return cuántos se agregaron. */
    fun importMonth(context: Context, month: java.time.YearMonth): Int {
        val text = FinanceVault.readNote(context, WhimLedger.fileName(month)) ?: return 0
        return WhimRepository(context).mergeMissing(WhimLedger.parse(text))
    }
}
