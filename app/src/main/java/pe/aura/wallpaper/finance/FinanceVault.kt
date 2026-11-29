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
    fun write(context: Context, plan: FinancePlan, state: FinanceState): Result<Unit> = runCatching {
        val t = tree(context) ?: error("Elige la carpeta de tu bóveda en Fondo → Sincronización.")
        if (!canWrite(context)) throw SecurityException("Aura solo tiene permiso de lectura en la carpeta.")
        val name = FinanceLedger.fileName(plan)
        val cr = context.contentResolver
        val doc = findChild(context, t, name)
            ?: DocumentsContract.createDocument(
                cr, DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t)),
                // octet-stream: el proveedor respeta el nombre tal cual (con ".md").
                "application/octet-stream", name,
            )
            ?: error("No se pudo crear la nota de registro.")
        val out = cr.openOutputStream(doc, "wt") ?: error("No se pudo abrir la nota de registro.")
        out.bufferedWriter().use { it.write(FinanceLedger.markdown(plan, state)) }
    }

    /** Estado guardado en el registro de la bóveda (null si no existe o no se puede leer). */
    fun read(context: Context, plan: FinancePlan): FinanceState? = runCatching {
        val t = tree(context) ?: return null
        val doc = findChild(context, t, FinanceLedger.fileName(plan)) ?: return null
        val text = context.contentResolver.openInputStream(doc)?.bufferedReader()?.use { it.readText() } ?: return null
        FinanceLedger.parseState(text)
    }.getOrNull()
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
