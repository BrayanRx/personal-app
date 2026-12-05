package pe.aura.wallpaper.mind

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import pe.aura.wallpaper.data.Settings

/**
 * Lee notas de la carpeta de Mente (elegida en Ajustes, solo lectura) a partir de rutas de la bóveda.
 * Cachea el listado de cada carpeta y vuelve a listar si una ruta no se encuentra.
 */
object MindNotes {
    /** Nota leída: texto, documento y su fecha de modificación (para detectar cambios). */
    data class Loaded(val text: String, val doc: Uri, val modified: Long)

    sealed interface Result {
        data class Ok(val note: Loaded) : Result
        /** No hay carpeta de Mente o se perdió el permiso. */
        data object NoAccess : Result
        data object NotFound : Result
    }

    private data class Node(val docId: String, val dir: Boolean)

    private val cache = HashMap<String, List<Pair<String, Node>>>()
    private var cachedTree: String? = null
    private val found = HashMap<String, Uri>()

    fun tree(context: Context): Uri? = Settings(context).mindTreeUri?.let(Uri::parse)

    fun hasAccess(context: Context): Boolean {
        val t = tree(context) ?: return false
        return context.contentResolver.persistedUriPermissions.any { it.uri == t && it.isReadPermission }
    }

    /** Busca y lee la nota [path] (relativa a la bóveda). */
    @Synchronized
    fun load(context: Context, path: String, carpetaMente: String?): Result {
        val t = tree(context)
        if (t == null || !hasAccess(context)) return Result.NoAccess
        if (cachedTree != t.toString()) { cache.clear(); found.clear(); cachedTree = t.toString() }
        val doc = found[path]?.takeIf { modified(context, it) != null } ?: resolve(context, t, path, carpetaMente)
            ?: run { cache.clear(); resolve(context, t, path, carpetaMente) }
            ?: return Result.NotFound
        found[path] = doc
        return runCatching {
            val text = context.contentResolver.openInputStream(doc)?.bufferedReader()?.use { it.readText() } ?: return Result.NotFound
            Result.Ok(Loaded(text, doc, modified(context, doc) ?: 0L))
        }.getOrElse { if (it is SecurityException) Result.NoAccess else Result.NotFound }
    }

    /** COLUMN_LAST_MODIFIED del documento (null si ya no existe). */
    fun modified(context: Context, doc: Uri): Long? = runCatching {
        context.contentResolver.query(doc, arrayOf(Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
    }.getOrNull()

    private fun resolve(context: Context, tree: Uri, path: String, carpetaMente: String?): Uri? = runCatching {
        val root = Node(DocumentsContract.getTreeDocumentId(tree), true)
        val segments = MindPaths.segments(path, carpetaMente)
        // La carpeta elegida puede ser "Mente" o la bóveda entera: probar sin y con el prefijo.
        val node = MindPaths.resolve(root, segments) { n -> children(context, tree, n) }
            ?: MindPaths.resolve(root, MindPaths.segments(path, null)) { n -> children(context, tree, n) }
        node?.takeIf { !it.dir }?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) }
    }.getOrNull()

    private fun children(context: Context, tree: Uri, node: Node): List<Pair<String, Node>> {
        if (!node.dir) return emptyList()
        return cache.getOrPut(node.docId) {
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, node.docId)
            val out = mutableListOf<Pair<String, Node>>()
            context.contentResolver.query(
                uri, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    out += name to Node(c.getString(0), c.getString(2) == Document.MIME_TYPE_DIR)
                }
            }
            out
        }
    }
}
