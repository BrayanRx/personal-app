package pe.aura.wallpaper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.aura.wallpaper.mind.Inline
import pe.aura.wallpaper.mind.MdBlock
import pe.aura.wallpaper.mind.MdLink
import pe.aura.wallpaper.mind.Markdown

private val TextMain = Color.White.copy(alpha = 0.9f)
private val TextDim = Color.White.copy(alpha = 0.55f)
private val Line = Color.White.copy(alpha = 0.12f)

/** Color de un callout de Obsidian según su tipo. */
private fun calloutColor(kind: String): Color = when (kind) {
    "tip", "hint", "important", "success", "check", "done" -> Color(0xFF5FC39A)
    "warning", "caution", "attention" -> Color(0xFFF2A06B)
    "danger", "error", "bug", "failure", "fail", "missing" -> Color(0xFFFF7B7B)
    "question", "help", "faq" -> Color(0xFFE8C766)
    "example" -> Color(0xFFB49CFF)
    "quote", "cite" -> Color(0xFF9AA0AA)
    else -> Color(0xFF6FA8FF) // note, info, abstract, summary, todo…
}

/**
 * Markdown de Obsidian con el tema oscuro: encabezados, listas, tablas, citas, callouts, código y enlaces.
 * Los [[wikilinks]] llaman a [onWiki]; los enlaces http los abre el sistema.
 */
@Composable
fun MarkdownText(markdown: String, onWiki: (MdLink.Wiki) -> Unit) {
    val blocks = remember(markdown) { Markdown.parse(markdown) }
    Blocks(blocks, onWiki)
}

@Composable
private fun Blocks(blocks: List<MdBlock>, onWiki: (MdLink.Wiki) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { Block(it, onWiki) }
    }
}

@Composable
private fun Block(b: MdBlock, onWiki: (MdLink.Wiki) -> Unit) {
    when (b) {
        is MdBlock.Heading -> Text(
            inline(b.text, onWiki),
            style = body().copy(fontSize = when (b.level) { 1 -> 22.sp; 2 -> 19.sp; 3 -> 17.sp; else -> 15.sp }, fontWeight = FontWeight.Normal),
            color = Color.White,
            modifier = Modifier.padding(top = 4.dp),
        )
        is MdBlock.Paragraph -> Text(inline(b.text, onWiki), style = body(), color = TextMain)
        is MdBlock.MdList -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            b.items.forEach { item ->
                Row(Modifier.padding(start = (item.level * 18).dp)) {
                    val marker = when {
                        item.checked == true -> "☑"
                        item.checked == false -> "☐"
                        item.ordered -> "${item.number}."
                        item.level % 2 == 0 -> "•"
                        else -> "◦"
                    }
                    Text(marker, style = body(), color = Accent, modifier = Modifier.widthIn(min = 18.dp).padding(end = 6.dp))
                    Text(
                        inline(item.text, onWiki), style = body(),
                        color = if (item.checked == true) TextDim else TextMain,
                    )
                }
            }
        }
        is MdBlock.Table -> MdTable(b, onWiki)
        is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.25f)))
            Box(Modifier.padding(start = 10.dp)) { Blocks(b.blocks, onWiki) }
        }
        is MdBlock.Callout -> Callout(b, onWiki)
        is MdBlock.Code -> Text(
            b.text,
            style = body().copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Normal),
            color = TextMain,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .horizontalScroll(rememberScrollState())
                .padding(10.dp),
        )
        is MdBlock.Hidden -> Text("(se ve en Obsidian)", style = body().copy(fontSize = 13.sp, fontStyle = FontStyle.Italic), color = TextDim)
        MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
    }
}

@Composable
private fun Callout(b: MdBlock.Callout, onWiki: (MdLink.Wiki) -> Unit) {
    val color = calloutColor(b.kind)
    var open by remember(b) { mutableStateOf(b.open) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().then(if (b.foldable) Modifier.clickable { open = !open } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(inline(b.title, onWiki), style = body().copy(fontWeight = FontWeight.Normal), color = color, modifier = Modifier.weight(1f))
            if (b.foldable) Text(if (open) "▾" else "▸", style = body(), color = color)
        }
        if (open && b.blocks.isNotEmpty()) Blocks(b.blocks, onWiki)
    }
}

@Composable
private fun MdTable(t: MdBlock.Table, onWiki: (MdLink.Wiki) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, Line, RoundedCornerShape(10.dp)),
    ) {
        (listOf(t.header) + t.rows).forEachIndexed { r, row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(if (r == 0) Color.White.copy(alpha = 0.08f) else if (r % 2 == 0) Color.White.copy(alpha = 0.03f) else Color.Transparent),
            ) {
                row.forEachIndexed { c, cell ->
                    if (c > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Line))
                    Text(
                        inline(cell, onWiki),
                        style = body().copy(fontSize = 14.sp, fontWeight = if (r == 0) FontWeight.Normal else FontWeight.Light),
                        color = if (r == 0) Color.White else TextMain,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            if (r < t.rows.size) Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        }
    }
}

/** Formato en línea → texto con estilos y enlaces tocables. */
private fun inline(text: String, onWiki: (MdLink.Wiki) -> Unit): AnnotatedString = buildAnnotatedString {
    val linkStyle = TextLinkStyles(SpanStyle(color = Accent, textDecoration = TextDecoration.Underline))
    Inline.parse(text).forEach { s ->
        val style = SpanStyle(
            fontWeight = if (s.bold) FontWeight.Medium else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            fontFamily = if (s.code) FontFamily.Monospace else null,
            background = when {
                s.code -> Color.White.copy(alpha = 0.1f)
                s.highlight -> Color(0x55E8C766)
                else -> Color.Unspecified
            },
            textDecoration = if (s.strike) TextDecoration.LineThrough else null,
        )
        when (val l = s.link) {
            null -> withStyle(style) { append(s.text) }
            is MdLink.Url -> withLink(LinkAnnotation.Url(l.url, linkStyle)) { withStyle(style) { append(s.text) } }
            is MdLink.Wiki -> withLink(LinkAnnotation.Clickable(l.target, linkStyle) { onWiki(l) }) { withStyle(style) { append(s.text) } }
        }
    }
}
