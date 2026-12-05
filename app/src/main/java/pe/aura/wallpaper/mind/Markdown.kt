package pe.aura.wallpaper.mind

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Una sección "## …" de una nota ([title] null = lo que hay antes del primer "## "). */
data class NoteSection(val title: String?, val body: String)

/** Partir una nota de Obsidian: sin frontmatter y por encabezados "## " (ignorando los que están en bloques de código). */
object NoteDoc {
    private val FENCE = Regex("""^\s*(```|~~~)""")

    fun stripFrontmatter(md: String): String {
        val lines = md.replace("\r\n", "\n").lines()
        if (lines.firstOrNull()?.trim() != "---") return lines.joinToString("\n")
        val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" || lines[it].trim() == "..." }
            ?: return lines.joinToString("\n")
        return lines.drop(end + 1).joinToString("\n")
    }

    fun sections(md: String): List<NoteSection> {
        val out = mutableListOf<NoteSection>()
        var title: String? = null
        val body = mutableListOf<String>()
        var inFence = false
        fun flush() {
            val text = body.joinToString("\n").trim('\n')
            // El preámbulo solo vale si trae algo más que el título "# …".
            val meaningful = if (title == null) text.lines().any { it.isNotBlank() && !it.trimStart().startsWith("# ") } else true
            if (title != null || meaningful) out += NoteSection(title, if (title == null) text.lines().filterNot { it.trimStart().startsWith("# ") }.joinToString("\n").trim('\n') else text)
            body.clear()
        }
        stripFrontmatter(md).lines().forEach { line ->
            if (FENCE.containsMatchIn(line)) inFence = !inFence
            if (!inFence && line.startsWith("## ")) {
                flush()
                title = line.removePrefix("## ").trim().trimEnd('#').trim()
            } else {
                body += line
            }
        }
        flush()
        return out
    }
}

/** Bloques de Markdown que sabe dibujar Aura. */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class ListItem(val level: Int, val ordered: Boolean, val number: Int, val checked: Boolean?, val text: String)
    data class MdList(val items: List<ListItem>) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    /** Callout de Obsidian: "> [!tip] Título"; con "-" empieza plegado, con "+" desplegado. */
    data class Callout(val kind: String, val title: String, val foldable: Boolean, val open: Boolean, val blocks: List<MdBlock>) : MdBlock
    data class Code(val lang: String, val text: String) : MdBlock
    /** Bloque que solo se ve en Obsidian (dataview, dataviewjs…). */
    data class Hidden(val lang: String) : MdBlock
    data object Rule : MdBlock
}

object Markdown {
    private val HIDDEN = setOf("dataview", "dataviewjs", "tasks", "query")
    private val FENCE = Regex("""^\s*(```+|~~~+)\s*([\w-]*).*$""")
    private val HEADING = Regex("""^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val RULE = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
    private val ITEM = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
    private val TASK = Regex("""^\[([ xX])]\s+(.*)$""")
    private val TABLE_SEP = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")
    private val CALLOUT = Regex("""^\[!([\w-]+)]([+-]?)\s*(.*)$""")

    fun parse(text: String): List<MdBlock> = parseLines(text.replace("\r\n", "\n").replace("\t", "    ").lines())

    private fun parseLines(lines: List<String>): List<MdBlock> {
        val out = mutableListOf<MdBlock>()
        val para = mutableListOf<String>()
        fun flushPara() {
            if (para.isNotEmpty()) out += MdBlock.Paragraph(para.joinToString("\n") { it.trim() })
            para.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = FENCE.matchEntire(line)
            when {
                fence != null -> {
                    flushPara()
                    val marker = fence.groupValues[1]
                    val lang = fence.groupValues[2].lowercase()
                    val end = (i + 1 until lines.size).firstOrNull { lines[it].trim().startsWith(marker) && lines[it].trim().trim(marker[0]).isEmpty() }
                        ?: lines.size
                    out += if (lang in HIDDEN) MdBlock.Hidden(lang) else MdBlock.Code(lang, lines.subList(i + 1, end).joinToString("\n"))
                    i = end + 1
                    continue
                }
                line.isBlank() -> flushPara()
                HEADING.matchEntire(line) != null -> {
                    flushPara()
                    val m = HEADING.matchEntire(line)!!
                    out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2])
                }
                RULE.matches(line) && para.isEmpty() -> out += MdBlock.Rule
                line.trimStart().startsWith(">") -> {
                    flushPara()
                    val inner = mutableListOf<String>()
                    while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                        inner += lines[i].trimStart().removePrefix(">").let { if (it.startsWith(" ")) it.drop(1) else it }
                        i++
                    }
                    out += quote(inner)
                    continue
                }
                line.contains('|') && i + 1 < lines.size && TABLE_SEP.matches(lines[i + 1]) && lines[i + 1].contains('-') -> {
                    flushPara()
                    val header = cells(line)
                    val rows = mutableListOf<List<String>>()
                    i += 2
                    while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                        rows += cells(lines[i]).let { r -> if (r.size < header.size) r + List(header.size - r.size) { "" } else r.take(header.size) }
                        i++
                    }
                    out += MdBlock.Table(header, rows)
                    continue
                }
                ITEM.matchEntire(line) != null && (para.isEmpty() || line.startsWith(" ").not()) -> {
                    flushPara()
                    val (block, next) = list(lines, i)
                    out += block
                    i = next
                    continue
                }
                else -> para += line
            }
            i++
        }
        flushPara()
        return out
    }

    private fun quote(inner: List<String>): MdBlock {
        val m = CALLOUT.matchEntire(inner.firstOrNull()?.trim() ?: "")
        if (m == null) return MdBlock.Quote(parseLines(inner))
        val kind = m.groupValues[1].lowercase()
        val fold = m.groupValues[2]
        val title = m.groupValues[3].trim().ifEmpty { kind.replaceFirstChar(Char::uppercase) }
        return MdBlock.Callout(kind, title, foldable = fold.isNotEmpty(), open = fold != "-", blocks = parseLines(inner.drop(1)))
    }

    /** Lista (con anidación por sangría y líneas de continuación). Devuelve el bloque y la línea siguiente. */
    private fun list(lines: List<String>, start: Int): Pair<MdBlock.MdList, Int> {
        val items = mutableListOf<MdBlock.ListItem>()
        val indents = mutableListOf<Int>()
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            val m = ITEM.matchEntire(line)
            if (m != null) {
                val indent = m.groupValues[1].length
                while (indents.isNotEmpty() && indents.last() > indent) indents.removeAt(indents.lastIndex)
                if (indents.isEmpty() || indents.last() < indent) indents += indent
                val marker = m.groupValues[2]
                val ordered = marker[0].isDigit()
                var text = m.groupValues[3]
                val task = TASK.matchEntire(text)
                val checked = task?.let { it.groupValues[1].isNotBlank() }
                if (task != null) text = task.groupValues[2]
                items += MdBlock.ListItem(indents.size - 1, ordered, if (ordered) marker.dropLast(1).toInt() else 0, checked, text)
            } else if (line.isNotBlank() && line.startsWith(" ") && items.isNotEmpty()) {
                val last = items.removeAt(items.lastIndex)
                items += last.copy(text = last.text + "\n" + line.trim())
            } else if (line.isBlank() && i + 1 < lines.size && ITEM.matchEntire(lines[i + 1]) != null) {
                // línea en blanco entre ítems: la lista sigue
            } else {
                break
            }
            i++
        }
        return MdBlock.MdList(items) to i
    }

    /** Celdas de una fila de tabla; respeta "\|" y los "|" de los [[enlaces|alias]]. */
    fun cells(row: String): List<String> {
        var r = row.trim()
        if (r.startsWith("|")) r = r.drop(1)
        if (r.endsWith("|") && !r.endsWith("\\|")) r = r.dropLast(1)
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        var i = 0
        while (i < r.length) {
            val c = r[i]
            when {
                c == '\\' && i + 1 < r.length && r[i + 1] == '|' -> { cur.append('|'); i++ }
                r.startsWith("[[", i) -> { depth++; cur.append("[["); i++ }
                r.startsWith("]]", i) && depth > 0 -> { depth--; cur.append("]]"); i++ }
                c == '|' && depth == 0 -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString().trim()
        return out
    }
}

/** Destino de un enlace dentro del texto. */
sealed interface MdLink {
    /** [[Nota]] / [[Nota#Encabezado]]: se abre en Obsidian. [file] vacío = la misma nota. */
    data class Wiki(val file: String, val heading: String?) : MdLink {
        /** Lo que va en el parámetro file= de obsidian://open. */
        val target: String get() = if (heading == null) file else "$file#$heading"
    }
    data class Url(val url: String) : MdLink
}

data class MdSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val highlight: Boolean = false,
    val link: MdLink? = null,
)

/** Formato en línea: **negrita**, *cursiva*, `código`, ~~tachado~~, ==resaltado==, [[wikilinks]], [texto](url) y URLs sueltas. */
object Inline {
    private data class Style(val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false, val highlight: Boolean = false)

    fun parse(text: String): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        val buf = StringBuilder()
        var st = Style()
        fun flush() {
            if (buf.isNotEmpty()) out += MdSpan(buf.toString(), st.bold, st.italic, strike = st.strike, highlight = st.highlight)
            buf.clear()
        }
        fun add(span: MdSpan) {
            flush()
            out += span.copy(bold = span.bold || st.bold, italic = span.italic || st.italic, strike = st.strike, highlight = st.highlight)
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val rest = text.length - i
            when {
                c == '\\' && rest > 1 && !text[i + 1].isLetterOrDigit() -> { buf.append(text[i + 1]); i += 2; continue }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) { add(MdSpan(text.substring(i + 1, end), code = true)); i = end + 1; continue }
                }
                text.startsWith("![[", i) || text.startsWith("[[", i) -> {
                    val open = if (c == '!') i + 3 else i + 2
                    val end = text.indexOf("]]", open)
                    if (end > open) {
                        add(wiki(text.substring(open, end)))
                        i = end + 2
                        continue
                    }
                }
                c == '[' || (c == '!' && text.startsWith("![", i)) -> {
                    val lb = if (c == '!') i + 1 else i
                    val close = text.indexOf("](", lb)
                    val paren = if (close > lb) text.indexOf(')', close + 2) else -1
                    if (close > lb && paren > close && !text.substring(lb + 1, close).contains('\n')) {
                        val label = text.substring(lb + 1, close)
                        val url = text.substring(close + 2, paren).trim().substringBefore(' ')
                        val link = if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) MdLink.Url(url)
                        else runCatching { URLDecoder.decode(url.replace("+", "%2B"), StandardCharsets.UTF_8.name()) }.getOrDefault(url)
                            .removeSuffix(".md").let { u -> MdLink.Wiki(u.substringBefore('#'), u.substringAfter('#', "").ifEmpty { null }) }
                        add(MdSpan(label.ifEmpty { url }, link = link))
                        i = paren + 1
                        continue
                    }
                }
                text.startsWith("https://", i) || text.startsWith("http://", i) -> {
                    var end = i
                    while (end < text.length && !text[end].isWhitespace() && text[end] != ')' && text[end] != '>') end++
                    while (end > i && text[end - 1] in ".,;:!?") end--
                    val url = text.substring(i, end)
                    add(MdSpan(url, link = MdLink.Url(url)))
                    i = end
                    continue
                }
                text.startsWith("**", i) || text.startsWith("__", i) -> {
                    val m = text.substring(i, i + 2)
                    if (st.bold || text.indexOf(m, i + 2) > i + 2) { flush(); st = st.copy(bold = !st.bold); i += 2; continue }
                }
                text.startsWith("~~", i) -> {
                    if (st.strike || text.indexOf("~~", i + 2) > i + 2) { flush(); st = st.copy(strike = !st.strike); i += 2; continue }
                }
                text.startsWith("==", i) -> {
                    if (st.highlight || text.indexOf("==", i + 2) > i + 2) { flush(); st = st.copy(highlight = !st.highlight); i += 2; continue }
                }
                c == '*' || c == '_' -> {
                    val prev = if (i > 0) text[i - 1] else ' '
                    val next = if (i + 1 < text.length) text[i + 1] else ' '
                    // "_" dentro de una palabra (nombre_de_archivo) no es cursiva.
                    val wordy = c == '_' && (prev.isLetterOrDigit() && next.isLetterOrDigit())
                    val opens = !st.italic && !next.isWhitespace() && text.indexOf(c, i + 1) > i + 1
                    val closes = st.italic && !prev.isWhitespace()
                    if (!wordy && (opens || closes)) { flush(); st = st.copy(italic = !st.italic); i++; continue }
                }
            }
            buf.append(c)
            i++
        }
        flush()
        return merge(out)
    }

    private fun wiki(inner: String): MdSpan {
        val target = inner.substringBefore('|').trim()
        val alias = inner.substringAfter('|', "").trim().ifEmpty { null }
        val file = target.substringBefore('#').trim()
        val heading = target.substringAfter('#', "").trim().ifEmpty { null }
        val shown = alias ?: when {
            heading == null -> file
            file.isEmpty() -> heading
            else -> "$file › $heading"
        }
        return MdSpan(shown, link = MdLink.Wiki(file, heading))
    }

    /** Une tramos consecutivos con el mismo estilo y sin enlace. */
    private fun merge(spans: List<MdSpan>): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        spans.forEach { s ->
            val last = out.lastOrNull()
            if (last != null && last.link == null && s.link == null && last.copy(text = s.text) == s) {
                out[out.lastIndex] = last.copy(text = last.text + s.text)
            } else {
                out += s
            }
        }
        return out
    }

    /** Texto plano (sin marcas) de un tramo de Markdown. */
    fun plain(text: String): String = parse(text).joinToString("") { it.text }
}
