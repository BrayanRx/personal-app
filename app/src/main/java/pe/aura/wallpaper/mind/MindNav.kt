package pe.aura.wallpaper.mind

import java.text.Normalizer

/** Rutas de la bóveda → documentos de la carpeta de Mente elegida en Ajustes. */
object MindPaths {
    fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

    /**
     * Segmentos de [path] relativos a la carpeta de Mente: se quita el prefijo "[carpetaMente]/" (la carpeta elegida
     * ya es esa). Comparación exacta tras NFC: sensible a tildes y a signos como "·", "—", "«»" o "()".
     */
    fun segments(path: String, carpetaMente: String?): List<String> {
        var p = nfc(path).trim().replace('\\', '/').trim('/')
        val prefix = carpetaMente?.let { nfc(it).trim().trim('/') }?.takeIf { it.isNotEmpty() }
        if (prefix != null && p.startsWith("$prefix/")) p = p.removePrefix("$prefix/")
        return p.split('/').filter { it.isNotEmpty() }
    }

    /** Baja segmento por segmento. El último acepta el nombre con o sin ".md". */
    fun <N> resolve(root: N, segments: List<String>, children: (N) -> List<Pair<String, N>>): N? {
        if (segments.isEmpty()) return null
        var node = root
        segments.forEachIndexed { i, seg ->
            val wanted = if (i == segments.lastIndex && !seg.endsWith(".md", ignoreCase = true)) setOf(seg, "$seg.md") else setOf(seg)
            node = children(node).firstOrNull { nfc(it.first) in wanted }?.second ?: return null
        }
        return node
    }
}

/** Un nivel de la navegación de Mente. */
sealed interface MindRoute {
    data object Root : MindRoute
    data object Settings : MindRoute
    data class Ex(val exId: String) : MindRoute
    data class Summary(val exId: String) : MindRoute
    data class Challenge(val exId: String, val challengeId: String) : MindRoute
    data class Models(val exId: String) : MindRoute
    data class Model(val exId: String, val titulo: String) : MindRoute
    data class Phrases(val exId: String) : MindRoute

    fun encode(): String = when (this) {
        Root -> "root"
        Settings -> "settings"
        is Ex -> "ex$SEP$exId"
        is Summary -> "summary$SEP$exId"
        is Challenge -> "challenge$SEP$exId$SEP$challengeId"
        is Models -> "models$SEP$exId"
        is Model -> "model$SEP$exId$SEP$titulo"
        is Phrases -> "phrases$SEP$exId"
    }

    companion object {
        private const val SEP = "\u001F"

        fun decode(s: String): MindRoute? {
            val p = s.split(SEP)
            return when (p[0]) {
                "root" -> Root
                "settings" -> Settings
                "ex" -> p.getOrNull(1)?.let(::Ex)
                "summary" -> p.getOrNull(1)?.let(::Summary)
                "challenge" -> if (p.size >= 3) Challenge(p[1], p[2]) else null
                "models" -> p.getOrNull(1)?.let(::Models)
                "model" -> if (p.size >= 3) Model(p[1], p[2]) else null
                "phrases" -> p.getOrNull(1)?.let(::Phrases)
                else -> null
            }
        }
    }
}

/** Pila de navegación ("carpetas"). Siempre empieza en [MindRoute.Root]. */
data class MindNav(val stack: List<MindRoute> = listOf(MindRoute.Root)) {
    val current: MindRoute get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    fun push(r: MindRoute) = if (r == current) this else MindNav(stack + r)
    fun pop() = if (canPop) MindNav(stack.dropLast(1)) else this
    /** Sube hasta la miga de pan [index] (0 = Mente). */
    fun popTo(index: Int) = MindNav(stack.take(index.coerceIn(0, stack.lastIndex) + 1))

    fun encode(): ArrayList<String> = ArrayList(stack.map { it.encode() })

    /** Etiquetas de las migas de pan ("Mente › Inglés › …"). */
    fun crumbs(state: MindState?): List<String> = stack.map { label(it, state) }

    /** Quita los niveles que ya no existen (p. ej. un ejercicio que desapareció de la nota). */
    fun validated(state: MindState?): MindNav {
        if (state == null) return MindNav()
        val ok = stack.takeWhile { r ->
            when (r) {
                MindRoute.Root, MindRoute.Settings -> true
                is MindRoute.Ex -> state.exercise(r.exId) != null
                is MindRoute.Summary -> state.exercise(r.exId) != null
                is MindRoute.Challenge -> state.exercise(r.exId)?.retos?.any { it.id == r.challengeId } == true
                is MindRoute.Models -> state.exercise(r.exId)?.let { state.modelsFor(it).isNotEmpty() } == true
                is MindRoute.Model -> state.exercise(r.exId)?.let { ex -> state.modelsFor(ex).any { it.titulo == r.titulo } } == true
                is MindRoute.Phrases -> state.exercise(r.exId)?.frases?.isNotEmpty() == true
            }
        }
        return MindNav(ok.ifEmpty { listOf(MindRoute.Root) })
    }

    companion object {
        fun decode(list: List<String>?): MindNav {
            val routes = list.orEmpty().mapNotNull(MindRoute::decode)
            return if (routes.firstOrNull() == MindRoute.Root) MindNav(routes) else MindNav()
        }

        /** La notificación de un ejercicio abre directamente su carpeta. */
        fun forExercise(exId: String) = MindNav(listOf(MindRoute.Root, MindRoute.Ex(exId)))

        fun label(r: MindRoute, state: MindState?): String = when (r) {
            MindRoute.Root -> "Mente"
            MindRoute.Settings -> "Ajustes"
            is MindRoute.Ex -> state?.exercise(r.exId)?.nombre ?: "Ejercicio"
            is MindRoute.Summary -> "Resumen"
            is MindRoute.Challenge -> state?.exercise(r.exId)?.retos?.firstOrNull { it.id == r.challengeId }?.tema ?: "Reto"
            is MindRoute.Models -> "Mejores modelos de negocio"
            is MindRoute.Model -> r.titulo
            is MindRoute.Phrases -> "Banco de frases"
        }
    }
}

/** Fila de la carpeta de un ejercicio. */
sealed interface FolderItem {
    data object Summary : FolderItem
    data class Item(val challenge: Challenge, val current: Boolean) : FolderItem
    data object Models : FolderItem
    data object Phrases : FolderItem
}

/** Qué se dibuja en una sección de la pantalla de un reto o modelo. */
enum class SectionKind { MARKDOWN, FORM, EVALUATION }

data class ShownSection(
    val title: String?,
    val kind: SectionKind,
    val markdown: String,
    val open: Boolean,
    val rubric: List<MindLogic.RubricRow> = emptyList(),
)

/** Contenido de las pantallas de Mente (lógica pura). */
object MindScreens {

    /** Resumen, retos (el más nuevo primero, marcado "actual"), mejores modelos y banco de frases. */
    fun folder(state: MindState, ex: Exercise): List<FolderItem> {
        val current = MindLogic.last(ex)
        val retos = listOfNotNull(current) + MindLogic.history(ex)
        return listOf(FolderItem.Summary) +
            retos.map { FolderItem.Item(it, it === current) } +
            listOfNotNull(
                FolderItem.Models.takeIf { state.modelsFor(ex).isNotEmpty() },
                FolderItem.Phrases.takeIf { ex.frases.isNotEmpty() },
            )
    }

    private val CLOSED = setOf("fuentes", "relacionadas", "referencias", "enlaces")

    private fun same(a: String?, b: String) = a != null && MindPaths.nfc(a).trim().equals(MindPaths.nfc(b).trim(), ignoreCase = true)

    /** Todas abiertas (la primera y la de evaluación siempre) salvo "Fuentes" y "Relacionadas". */
    fun openByDefault(title: String?, index: Int, ex: Exercise): Boolean =
        index == 0 || same(title, ex.seccionEvaluacion) || same(title, ex.seccionRespuesta) ||
            title?.let { MindPaths.nfc(it).trim().lowercase() !in CLOSED } ?: true

    /** Markdown de una respuesta: etiqueta en negrita y texto. */
    fun answerMarkdown(ex: Exercise, answer: Answer?): String =
        answer?.display(ex.fields)?.joinToString("\n\n") { (label, text) -> "**$label**\n$text" }.orEmpty()

    private fun evaluationMarkdown(ex: Exercise, c: Challenge): String = listOfNotNull(
        c.evaluacion?.version?.let { "**${ex.etiquetaVersion}**\n$it" },
        MindLogic.tipFor(ex, c)?.let { "**Para la próxima:** $it" },
    ).joinToString("\n\n")

    /**
     * Secciones de un reto. Con la nota: sus secciones "## ", cambiando la de respuesta por el formulario si está
     * pendiente y poniendo la rúbrica arriba de la de evaluación si está evaluado. Sin la nota: lo del JSON.
     */
    fun challenge(ex: Exercise, c: Challenge, view: Estado, note: String?, answer: Answer?): List<ShownSection> {
        val rubric = if (view == Estado.EVALUADO) MindLogic.rubric(ex, c) else emptyList()
        val out = mutableListOf<ShownSection>()
        if (note != null) {
            NoteDoc.sections(note).forEachIndexed { i, s ->
                val open = openByDefault(s.title, i, ex)
                out += when {
                    same(s.title, ex.seccionRespuesta) && view == Estado.PENDIENTE -> ShownSection(s.title, SectionKind.FORM, "", true)
                    same(s.title, ex.seccionRespuesta) && s.body.isBlank() -> ShownSection(s.title, SectionKind.MARKDOWN, answerMarkdown(ex, answer), open)
                    same(s.title, ex.seccionEvaluacion) && view == Estado.EVALUADO ->
                        ShownSection(s.title, SectionKind.EVALUATION, s.body.ifBlank { evaluationMarkdown(ex, c) }, true, rubric)
                    else -> ShownSection(s.title, SectionKind.MARKDOWN, s.body, open)
                }
            }
            if (view == Estado.PENDIENTE && out.none { it.kind == SectionKind.FORM }) {
                out += ShownSection(ex.seccionRespuesta, SectionKind.FORM, "", true)
            }
            if (view == Estado.EVALUADO && out.none { it.kind == SectionKind.EVALUATION }) {
                out += ShownSection(ex.seccionEvaluacion, SectionKind.EVALUATION, evaluationMarkdown(ex, c), true, rubric)
            }
            return out
        }
        c.tendencia?.let { out += ShownSection("Tendencia", SectionKind.MARKDOWN, it, true) }
        c.pregunta?.let { out += ShownSection("Pregunta", SectionKind.MARKDOWN, it, true) }
        out += when (view) {
            Estado.PENDIENTE -> ShownSection(ex.seccionRespuesta, SectionKind.FORM, "", true)
            else -> ShownSection(ex.seccionRespuesta, SectionKind.MARKDOWN, answerMarkdown(ex, answer).ifBlank { "_Tu respuesta aún no está en la nota._" }, true)
        }
        if (view == Estado.EVALUADO) out += ShownSection(ex.seccionEvaluacion, SectionKind.EVALUATION, evaluationMarkdown(ex, c), true, rubric)
        return out
    }

    /** Secciones de un mejor modelo: su nota completa o, sin ella, resumen, rúbrica con motivos, versión y prueba. */
    fun model(ex: Exercise, m: BusinessModel, note: String?): List<ShownSection> {
        if (note != null) {
            return NoteDoc.sections(note).mapIndexed { i, s ->
                val isScore = s.title?.lowercase()?.contains("puntaje") == true
                ShownSection(s.title, if (isScore) SectionKind.EVALUATION else SectionKind.MARKDOWN, s.body, openByDefault(s.title, i, ex),
                    if (isScore) MindLogic.rubric(ex, m) else emptyList())
            }
        }
        return listOfNotNull(
            m.resumen?.let { ShownSection("Resumen", SectionKind.MARKDOWN, it, true) },
            MindLogic.rubric(ex, m).takeIf { it.isNotEmpty() }?.let { ShownSection("Desglose del puntaje", SectionKind.EVALUATION, "", true, it) },
            m.version?.let { ShownSection("Versión realista", SectionKind.MARKDOWN, it, true) },
            m.prueba?.let { ShownSection("Prueba barata", SectionKind.MARKDOWN, it, true) },
        )
    }

    /** Frases que contienen [query] en inglés o español (sin distinguir tildes ni mayúsculas); las más nuevas primero. */
    fun phrases(ex: Exercise, query: String): List<Phrase> {
        val q = fold(query.trim())
        return ex.frases.withIndex()
            .filter { q.isEmpty() || fold(it.value.en).contains(q) || fold(it.value.es).contains(q) }
            .sortedWith(compareByDescending<IndexedValue<Phrase>> { it.value.fecha ?: java.time.LocalDate.MIN }.thenBy { it.index })
            .map { it.value }
    }

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
