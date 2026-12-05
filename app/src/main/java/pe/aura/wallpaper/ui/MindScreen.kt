package pe.aura.wallpaper.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.mind.Answer
import pe.aura.wallpaper.mind.BusinessModel
import pe.aura.wallpaper.mind.Challenge
import pe.aura.wallpaper.mind.Estado
import pe.aura.wallpaper.mind.Exercise
import pe.aura.wallpaper.mind.FolderItem
import pe.aura.wallpaper.mind.MdLink
import pe.aura.wallpaper.mind.MindActions
import pe.aura.wallpaper.mind.MindAlarms
import pe.aura.wallpaper.mind.MindLocal
import pe.aura.wallpaper.mind.MindLogic
import pe.aura.wallpaper.mind.MindNav
import pe.aura.wallpaper.mind.MindNotes
import pe.aura.wallpaper.mind.MindRepository
import pe.aura.wallpaper.mind.MindRoute
import pe.aura.wallpaper.mind.MindScreens
import pe.aura.wallpaper.mind.MindState
import pe.aura.wallpaper.mind.MindVault
import pe.aura.wallpaper.mind.SectionKind
import pe.aura.wallpaper.mind.ShownSection
import pe.aura.wallpaper.mind.StepKind
import pe.aura.wallpaper.sync.SyncCore
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val MindWarn = Color(0xFFFFB4A8)
private val DialogBg = Color(0xFF1D1F26)
private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", ES)
private val HHMM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_NAMES = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")

private fun fmtDate(d: LocalDate?) = d?.format(DATE) ?: "sin fecha"

private fun estadoLabel(e: Estado) = when (e) {
    Estado.PENDIENTE -> "pendiente"
    Estado.RESPONDIDO -> "respondido"
    Estado.EVALUADO -> "evaluado"
}

private fun estadoColor(e: Estado) = when (e) {
    Estado.PENDIENTE -> MindWarn
    Estado.RESPONDIDO -> Color(0xFF6FA8FF)
    Estado.EVALUADO -> Color(0xFF5FC39A)
}

/** Copia un prompt y abre la app de Claude (o avisa si la nota no lo trae). */
private fun copyPrompt(context: Context, prompt: String?, label: String) {
    if (prompt == null) {
        toast(context, "La nota no trae este prompt")
        return
    }
    if (!MindActions.copyPrompt(context, prompt, label)) toast(context, "Prompt copiado")
}

private fun openNote(context: Context, vault: String?, note: String?) = when {
    vault == null -> toast(context, "Falta el nombre de la bóveda (Mente › Ajustes)")
    note == null -> toast(context, "La nota no trae la ruta")
    !MindActions.openObsidian(context, vault, note) -> toast(context, "Instala Obsidian para abrir la nota")
    else -> Unit
}

/** Datos compartidos por todas las pantallas de Mente. */
private class MindCtx(
    val state: MindState,
    val settings: Settings,
    val local: MindLocal,
    val answered: Set<String>,
    val sent: Map<String, Answer>,
    val vault: String?,
    val refreshTick: Int,
    val go: (MindRoute) -> Unit,
    val changed: () -> Unit,
)

/**
 * Mente navega como carpetas: Mente › ejercicio › (Resumen · retos · Mejores modelos · Banco de frases).
 * [nav] lo guarda quien llama (sobrevive a rotar y a cambiar de pestaña); Atrás lo maneja MainActivity.
 */
@Composable
fun MindScreen(settings: Settings, version: Int, nav: MindNav, onNav: (MindNav) -> Unit, refreshTick: Int) {
    val context = LocalContext.current
    var localTick by remember { mutableIntStateOf(0) }
    val state = remember(version) { MindRepository(context).state() }
    val local = remember { MindLocal(context.filesDir) }
    val answered = remember(version, localTick) { settings.mindAnswered }
    val sent = remember(version, localTick) { local.sent() }
    val vault = remember(version, localTick) { MindActions.vault(context, state) }

    // Si la nota cambió y un nivel abierto ya no existe, subir hasta uno válido.
    val valid = remember(nav, state) { nav.validated(state) }
    LaunchedEffect(valid) { if (valid != nav) onNav(valid) }

    Breadcrumbs(valid.crumbs(state)) { onNav(valid.popTo(it)) }

    if (state == null || state.ejercicios.isEmpty()) {
        if (valid.current == MindRoute.Settings) {
            MindSettings(settings, state?.vault) { localTick++ }
        } else {
            Section("Mente") {
                Hint(
                    "Crea en tu bóveda una nota cuyo nombre contenga «${SyncCore.MIND_MARKER}» con un bloque json " +
                        "(ver README). Claude la actualiza y Aura la lee sola.",
                )
            }
            FolderRow(Glyph.GEAR, "Ajustes", "Bóveda, carpeta de Mente y recordatorios") { onNav(valid.push(MindRoute.Settings)) }
        }
        return
    }

    val ctx = MindCtx(state, settings, local, answered, sent, vault, refreshTick, go = { onNav(valid.push(it)) }, changed = { localTick++ })
    when (val r = valid.current) {
        MindRoute.Root -> RootFolder(ctx)
        MindRoute.Settings -> MindSettings(settings, state.vault) { localTick++ }
        is MindRoute.Ex -> state.exercise(r.exId)?.let { ExerciseFolder(ctx, it) }
        is MindRoute.Summary -> state.exercise(r.exId)?.let { SummaryScreen(ctx, it) }
        is MindRoute.Challenge -> state.exercise(r.exId)?.let { ex ->
            ex.retos.firstOrNull { it.id == r.challengeId }?.let { ChallengeScreen(ctx, ex, it) }
        }
        is MindRoute.Models -> state.exercise(r.exId)?.let { ModelsFolder(ctx, it) }
        is MindRoute.Model -> state.exercise(r.exId)?.let { ex ->
            state.modelsFor(ex).firstOrNull { it.titulo == r.titulo }?.let { ModelScreen(ctx, ex, it) }
        }
        is MindRoute.Phrases -> state.exercise(r.exId)?.let { PhrasesScreen(it) }
    }
}

// ---------- Piezas de navegación ----------

@Composable
private fun Breadcrumbs(crumbs: List<String>, onTap: (Int) -> Unit) {
    if (crumbs.size <= 1) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        crumbs.forEachIndexed { i, label ->
            if (i > 0) Text("  ›  ", style = body().copy(fontSize = 13.sp), color = Color.White.copy(alpha = 0.35f))
            val last = i == crumbs.lastIndex
            Text(
                label,
                style = body().copy(fontSize = 13.sp, fontWeight = if (last) FontWeight.Normal else FontWeight.Light),
                color = if (last) Color.White else Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (last) Modifier else Modifier.clickable { onTap(i) }.padding(vertical = 4.dp),
            )
        }
    }
}

private enum class Glyph { FOLDER, NOTE, CHART, GEAR }

/** Ícono simple dibujado (carpeta, nota, gráfico o ajustes). */
@Composable
private fun GlyphIcon(g: Glyph, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.6.dp.toPx())
        when (g) {
            Glyph.FOLDER -> {
                drawRoundRect(tint, Offset(0f, h * 0.12f), Size(w * 0.45f, h * 0.25f), CornerRadius(3f), style = stroke)
                drawRoundRect(tint, Offset(0f, h * 0.25f), Size(w, h * 0.62f), CornerRadius(4f), style = stroke)
            }
            Glyph.NOTE -> {
                drawRoundRect(tint, Offset(w * 0.15f, 0f), Size(w * 0.7f, h), CornerRadius(4f), style = stroke)
                listOf(0.3f, 0.5f, 0.7f).forEach { y -> drawLine(tint, Offset(w * 0.3f, h * y), Offset(w * 0.7f, h * y), stroke.width) }
            }
            Glyph.CHART -> listOf(0.4f, 0.75f, 0.55f).forEachIndexed { i, f ->
                drawRoundRect(tint, Offset(w * (0.08f + i * 0.32f), h * (1 - f)), Size(w * 0.22f, h * f), CornerRadius(3f))
            }
            Glyph.GEAR -> {
                drawCircle(tint, w * 0.34f, style = stroke)
                drawCircle(tint, w * 0.12f)
            }
        }
    }
}

/** Fila de "carpeta": ícono, título, subtítulo, chips y chevron. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderRow(glyph: Glyph, title: String, subtitle: String?, chips: List<Pair<String, Color>> = emptyList(), onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, if (glyph == Glyph.FOLDER) Accent else Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = body().copy(fontSize = 16.sp), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = body().copy(fontSize = 13.sp), color = Color.White.copy(alpha = 0.5f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                chips.forEach { (t, c) -> Chip(t, c) }
            }
        }
        Text("›", style = body().copy(fontSize = 24.sp), color = Color.White.copy(alpha = 0.35f), modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Chip(text: String, color: Color = Color.White) = Text(
    text,
    style = body().copy(fontSize = 12.sp),
    color = color,
    modifier = Modifier
        .clip(RoundedCornerShape(50))
        .background(color.copy(alpha = 0.12f))
        .padding(horizontal = 8.dp, vertical = 2.dp),
)

// ---------- Mente (raíz) y carpeta de un ejercicio ----------

private fun stepLabel(ex: Exercise, answered: Set<String>): String = when (MindLogic.nextStep(ex, answered).kind) {
    StepKind.NUEVO -> "Pide un reto nuevo"
    StepKind.RESPONDER -> "Responde el reto"
    StepKind.EVALUAR -> "Pide la evaluación"
}

@Composable
private fun RootFolder(ctx: MindCtx) {
    ctx.state.ejercicios.forEach { ex ->
        val last = MindLogic.evaluated(ex).lastOrNull()?.puntaje
        FolderRow(
            Glyph.FOLDER, ex.nombre,
            stepLabel(ex, ctx.answered) + (last?.let { " · último $it/${ex.maxScore}" } ?: ""),
        ) { ctx.go(MindRoute.Ex(ex.id)) }
    }
    FolderRow(Glyph.GEAR, "Ajustes", "Bóveda, carpeta de Mente y recordatorios") { ctx.go(MindRoute.Settings) }
}

@Composable
private fun ExerciseFolder(ctx: MindCtx, ex: Exercise) {
    MindScreens.folder(ctx.state, ex).forEach { item ->
        when (item) {
            FolderItem.Summary -> FolderRow(Glyph.CHART, "Resumen", stepLabel(ex, ctx.answered)) { ctx.go(MindRoute.Summary(ex.id)) }
            is FolderItem.Item -> {
                val c = item.challenge
                val view = MindLogic.view(ex, c, ctx.answered)
                FolderRow(
                    Glyph.NOTE, c.tema, fmtDate(c.fecha),
                    listOfNotNull(
                        ("actual" to Accent).takeIf { item.current },
                        estadoLabel(view) to estadoColor(view),
                        c.puntaje?.let { "$it/${ex.maxScore}" to Color.White },
                    ),
                ) { ctx.go(MindRoute.Challenge(ex.id, c.id)) }
            }
            FolderItem.Models -> FolderRow(Glyph.FOLDER, "Mejores modelos de negocio", "${ctx.state.modelsFor(ex).size} modelos") {
                ctx.go(MindRoute.Models(ex.id))
            }
            FolderItem.Phrases -> FolderRow(Glyph.FOLDER, "Banco de frases", "${ex.frases.size} frases") { ctx.go(MindRoute.Phrases(ex.id)) }
        }
    }
}

// ---------- Resumen ----------

@Composable
private fun PromptButtons(ex: Exercise, ctx: MindCtx) {
    val context = LocalContext.current
    val step = MindLogic.nextStep(ex, ctx.answered)
    val (label, prompt) = when (step.kind) {
        StepKind.NUEVO -> "Pedir reto nuevo" to ex.promptNuevo
        StepKind.RESPONDER -> "Copiar «pista»" to ex.promptPista
        StepKind.EVALUAR -> "Copiar prompt de evaluación" to ex.promptEvaluar
    }
    Button(onClick = { copyPrompt(context, prompt, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
        Text(label, style = body())
    }
}

@Composable
private fun SummaryScreen(ctx: MindCtx, ex: Exercise) {
    val evaluated = MindLogic.evaluated(ex)
    var selected by remember { mutableStateOf<Challenge?>(null) }
    Section(ex.nombre) {
        Text(stepLabel(ex, ctx.answered), style = body().copy(fontSize = 18.sp), color = Color.White)
        PromptButtons(ex, ctx)
        if (evaluated.isEmpty()) {
            Hint("Aún no hay retos evaluados.")
        } else {
            val shown = evaluated.takeLast(12)
            ScoreBars(shown.map { it.puntaje!!.coerceIn(0, ex.maxScore) }, ex.maxScore) { selected = shown[it] }
            val avg = MindLogic.averageLast5(ex)
            Text(
                "Último: ${evaluated.last().puntaje}/${ex.maxScore}" + (avg?.let { " · promedio (últimos 5): ${fmt1(it)}" } ?: ""),
                style = body(), color = Color.White,
            )
            MindLogic.weakestAxis(ex)?.let { Text("Para la próxima: ${ex.axisName(it)}", style = body(), color = MindWarn) }
            Hint("Toca una barra para ver sus ejes.")
        }
        val days = DayOfWeek.values().filter { it in ex.dias }.joinToString(", ") { DAY_NAMES[it.ordinal] }
        Hint(
            if (ex.hora != null && days.isNotEmpty()) "Recordatorio: $days · ${ex.hora.format(HHMM)}"
            else "Sin recordatorio (la nota no trae días y hora).",
        )
    }
    selected?.let { c ->
        InfoDialog(c.tema, onDismiss = { selected = null }) {
            Text("${fmtDate(c.fecha)} · ${c.puntaje}/${ex.maxScore}", style = body(), color = Color.White)
            Rubric(MindLogic.rubric(ex, c), withReasons = false)
        }
    }
}

/** Barras de puntajes; al tocar una se informa su índice. */
@Composable
private fun ScoreBars(scores: List<Int>, max: Int, onTap: (Int) -> Unit) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(80.dp)
            .pointerInput(scores) {
                detectTapGestures { p -> onTap((p.x / (size.width.toFloat() / scores.size)).toInt().coerceIn(0, scores.lastIndex)) }
            },
    ) {
        val slot = size.width / scores.size
        val barW = slot * 0.55f
        scores.forEachIndexed { i, s ->
            val h = (size.height * s / max.toFloat()).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = if (i == scores.lastIndex) Accent else Color.White.copy(alpha = 0.35f),
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
    }
}

// ---------- Nota en vivo ----------

/** Estado de la nota de la bóveda: resultado de la última lectura y hora. */
private class LiveNote(val result: MindNotes.Result?, val at: LocalTime?) {
    val text: String? get() = (result as? MindNotes.Result.Ok)?.note?.text
}

/**
 * Lee la nota al abrir, al volver a la app y al deslizar para refrescar ([refreshTick]); mientras la pantalla está
 * visible consulta cada ~5 s la fecha de modificación y la relee si cambió.
 */
@Composable
private fun rememberLiveNote(path: String?, carpetaMente: String?, refreshTick: Int): LiveNote {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var live by remember(path) { mutableStateOf(LiveNote(null, null)) }
    LaunchedEffect(path, refreshTick, carpetaMente) {
        if (path == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var r = withContext(Dispatchers.IO) { MindNotes.load(context, path, carpetaMente) }
            live = LiveNote(r, LocalTime.now())
            while (isActive) {
                delay(5_000)
                val ok = r as? MindNotes.Result.Ok ?: continue
                val modified = withContext(Dispatchers.IO) { MindNotes.modified(context, ok.note.doc) }
                if (modified != ok.note.modified) {
                    r = withContext(Dispatchers.IO) { MindNotes.load(context, path, carpetaMente) }
                    live = LiveNote(r, LocalTime.now())
                }
            }
        }
    }
    return live
}

/** Línea de estado de la nota: "Actualizado hh:mm" o el aviso de acceso. */
@Composable
private fun NoteStatus(live: LiveNote, hasPath: Boolean, ctx: MindCtx) {
    when (live.result) {
        is MindNotes.Result.Ok -> Hint("Actualizado ${live.at?.format(HHMM)} · desliza hacia abajo para refrescar")
        MindNotes.Result.NoAccess -> Text(
            "Da acceso a la carpeta Mente para ver la nota completa ›",
            style = body().copy(fontSize = 13.sp), color = MindWarn,
            modifier = Modifier.clickable { ctx.go(MindRoute.Settings) },
        )
        MindNotes.Result.NotFound -> Hint("No encontré la nota en la carpeta de Mente; muestro lo de la nota de estado.")
        null -> if (hasPath) Hint("Leyendo la nota…")
    }
}

/** Sección plegable ("mini-carpeta") con título y flecha. */
@Composable
private fun FoldSection(key: String, title: String?, initiallyOpen: Boolean, content: @Composable () -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(initiallyOpen) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = body().copy(fontSize = 17.sp, fontWeight = FontWeight.Normal), color = Color.White, modifier = Modifier.weight(1f))
                Text(if (open) "▾" else "▸", style = body().copy(fontSize = 18.sp), color = Accent)
            }
        }
        if (open || title == null) content()
    }
}

/** Abre un [[wikilink]] en Obsidian; "[[#Encabezado]]" apunta a la misma nota. */
private fun wikiOpener(context: Context, vault: String?, currentNote: String?): (MdLink.Wiki) -> Unit = { link ->
    val file = link.file.ifEmpty { currentNote?.removeSuffix(".md") ?: "" }
    openNote(context, vault, if (link.heading == null) file else "$file#${link.heading}")
}

@Composable
private fun Sections(sections: List<ShownSection>, keyPrefix: String, ctx: MindCtx, noteForLinks: String?, form: @Composable () -> Unit) {
    val context = LocalContext.current
    val onWiki = wikiOpener(context, ctx.vault, noteForLinks)
    sections.forEachIndexed { i, s ->
        FoldSection("$keyPrefix/$i/${s.title}", s.title, s.open) {
            when (s.kind) {
                SectionKind.FORM -> form()
                SectionKind.EVALUATION -> {
                    if (s.rubric.isNotEmpty()) Rubric(s.rubric, withReasons = true)
                    if (s.markdown.isNotBlank()) MarkdownText(s.markdown, onWiki)
                }
                SectionKind.MARKDOWN ->
                    if (s.markdown.isBlank()) Hint("(vacía)") else MarkdownText(s.markdown, onWiki)
            }
        }
    }
}

// ---------- Reto ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChallengeScreen(ctx: MindCtx, ex: Exercise, c: Challenge) {
    val context = LocalContext.current
    val view = MindLogic.view(ex, c, ctx.answered)
    val isCurrent = MindLogic.last(ex) === c
    val answer = MindLogic.answerFor(ex, c, ctx.sent)
    val live = rememberLiveNote(c.nota, ctx.state.carpetaMente, ctx.refreshTick)
    var offerEvaluation by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(c.tema, style = body().copy(fontSize = 21.sp, fontWeight = FontWeight.Normal), color = Color.White)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Chip(fmtDate(c.fecha))
            Chip(estadoLabel(view), estadoColor(view))
            c.puntaje?.let { Chip("$it/${ex.maxScore}", Accent) }
            if (isCurrent) Chip("actual", Accent)
        }
        // Barra de acciones según el estado.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                view == Estado.PENDIENTE -> Button(onClick = { copyPrompt(context, ex.promptPista, ex.nombre) }, colors = subtleButton()) {
                    Text("Copiar «pista»", style = body())
                }
                view == Estado.RESPONDIDO -> Button(onClick = { copyPrompt(context, ex.promptEvaluar, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                    Text("Copiar prompt de evaluación", style = body())
                }
                isCurrent -> Button(onClick = { copyPrompt(context, ex.promptNuevo, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                    Text("Pedir reto nuevo", style = body())
                }
            }
            Button(onClick = { openNote(context, ctx.vault, c.nota) }, colors = subtleButton()) { Text("Abrir en Obsidian", style = body()) }
        }
        NoteStatus(live, c.nota != null, ctx)
    }

    val sections = remember(live.text, view, answer, c) { MindScreens.challenge(ex, c, view, live.text, answer) }
    Sections(sections, "${ex.id}/${c.id}", ctx, c.nota) {
        AnswerForm(ex, c, ctx) {
            offerEvaluation = true
            ctx.changed()
        }
    }

    if (offerEvaluation) {
        AlertDialog(
            onDismissRequest = { offerEvaluation = false },
            containerColor = DialogBg,
            title = { Text("Respuesta enviada", style = body().copy(fontSize = 20.sp), color = Color.White) },
            text = { Text("Quedó en la nota «Mente — respuestas desde Aura». Ahora pide la evaluación a Claude.", style = body(), color = Color.White) },
            confirmButton = {
                TextButton(onClick = {
                    offerEvaluation = false
                    copyPrompt(context, ex.promptEvaluar, ex.nombre)
                }) { Text("Copiar prompt de evaluación", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { offerEvaluation = false }) { Text("Luego", color = Color.White.copy(alpha = 0.7f)) } },
        )
    }
}

/** Un campo por cada elemento de "campos" (alto según "lineas"), borrador local, Enviar y Copiar pista. */
@Composable
private fun AnswerForm(ex: Exercise, c: Challenge, ctx: MindCtx, onSent: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = MindLogic.localKey(ex, c)
    val fields = ex.fields
    var draft by remember(key) { mutableStateOf(ctx.local.draft(key) ?: Answer()) }
    var sending by remember { mutableStateOf(false) }

    fields.forEach { f ->
        OutlinedTextField(
            value = draft[f.id],
            onValueChange = { v ->
                draft = draft.with(f.id, v)
                ctx.local.saveDraft(key, draft) // borrador local: sobrevive a cerrar la app
            },
            label = { Text(f.etiqueta) },
            minLines = f.lineas,
            textStyle = body().copy(color = Color.White),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val complete = draft.isComplete(fields)
    if (!complete) Hint(if (fields.size == 1) "Escribe tu respuesta para enviar. El borrador se guarda solo." else "Completa los ${fields.size} campos para enviar. El borrador se guarda solo.")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            enabled = complete && !sending,
            onClick = {
                sending = true
                val answer = draft.trimmed(fields).copy(enviado = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString())
                scope.launch(Dispatchers.IO) {
                    val result = MindVault.writeAnswer(context, ex.id, c.id, answer)
                    result.onSuccess {
                        ctx.local.markSent(key, answer)
                        ctx.settings.mindAnswered = ctx.settings.mindAnswered + key
                    }
                    withContext(Dispatchers.Main) {
                        sending = false
                        result.onSuccess { onSent() }
                            .onFailure { toast(context, "No se pudo enviar: ${it.message ?: it.javaClass.simpleName}") }
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
        ) { Text(if (sending) "Enviando…" else "Enviar", style = body()) }
        Button(onClick = { copyPrompt(context, ex.promptPista, ex.nombre) }, colors = subtleButton()) { Text("Copiar «pista»", style = body()) }
    }
}

/** Tabla de ejes: nombre, puntos (●○), puntaje y, si hay, el motivo. El eje más bajo va resaltado. */
@Composable
private fun Rubric(rows: List<MindLogic.RubricRow>, withReasons: Boolean) {
    if (rows.isEmpty()) {
        Hint("La evaluación no trae ejes.")
        return
    }
    val weakest = rows.filter { it.puntaje != null }.minWithOrNull(compareBy({ it.puntaje }, { it.id }))?.id
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            val color = if (row.id == weakest) MindWarn else Color.White
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.nombre, style = body(), color = color, modifier = Modifier.weight(1f))
                    Text(
                        row.puntaje?.let { "●".repeat(it) + "○".repeat(5 - it) + "  $it/5" } ?: "—",
                        style = body(), color = if (row.id == weakest) MindWarn else Accent,
                    )
                }
                if (withReasons && row.motivo != null) Text(row.motivo, style = body().copy(fontSize = 13.sp), color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

// ---------- Mejores modelos ----------

@Composable
private fun ModelsFolder(ctx: MindCtx, ex: Exercise) {
    val models = ctx.state.modelsFor(ex)
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val rubros = MindLogic.rubros(models)
    if (rubros.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf<String?>(null) + rubros).forEach { r ->
                FilterChip(
                    selected = filter.equals(r, ignoreCase = true),
                    onClick = { filter = r },
                    label = { Text(r ?: "Todos", style = body().copy(fontSize = 13.sp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = Color.White.copy(alpha = 0.8f),
                        selectedContainerColor = Accent.copy(alpha = 0.25f),
                        selectedLabelColor = Color.White,
                    ),
                )
            }
        }
    }
    MindLogic.rank(models, filter).forEachIndexed { i, m ->
        FolderRow(
            Glyph.NOTE, "${i + 1}. ${m.titulo}",
            listOfNotNull(m.puntaje?.let { "$it/25" }, MindLogic.originLabel(m.origen)).joinToString(" · "),
            m.rubros.map { it to Color.White },
        ) { ctx.go(MindRoute.Model(ex.id, m.titulo)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelScreen(ctx: MindCtx, ex: Exercise, m: BusinessModel) {
    val context = LocalContext.current
    val live = rememberLiveNote(m.nota, ctx.state.carpetaMente, ctx.refreshTick)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(m.titulo, style = body().copy(fontSize = 21.sp, fontWeight = FontWeight.Normal), color = Color.White)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            m.puntaje?.let { Chip("$it/25", Accent) }
            Chip(MindLogic.originLabel(m.origen))
            m.fecha?.let { Chip(fmtDate(it)) }
            m.rubros.forEach { Chip(it) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { openNote(context, ctx.vault, m.nota) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                Text("Abrir en Obsidian", style = body())
            }
            if (m.fuente != null) Button(onClick = { openNote(context, ctx.vault, m.fuente) }, colors = subtleButton()) { Text("Ver origen", style = body()) }
        }
        NoteStatus(live, m.nota != null, ctx)
    }
    val sections = remember(live.text, m) { MindScreens.model(ex, m, live.text) }
    if (sections.isEmpty()) Hint("La nota de estado no trae detalle de este modelo.")
    Sections(sections, "model/${m.titulo}", ctx, m.nota) {}
}

// ---------- Banco de frases ----------

@Composable
private fun PhrasesScreen(ex: Exercise) {
    var query by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        label = { Text("Buscar en inglés o español") },
        textStyle = body().copy(color = Color.White),
        modifier = Modifier.fillMaxWidth(),
    )
    val list = MindScreens.phrases(ex, query)
    if (list.isEmpty()) Hint("Sin resultados.")
    list.forEach { p ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(p.en, style = body().copy(fontSize = 16.sp, fontWeight = FontWeight.Normal), color = Color.White)
            Text(p.es, style = body(), color = Color.White.copy(alpha = 0.75f))
            p.fecha?.let { Text(fmtDate(it), style = body().copy(fontSize = 12.sp), color = Color.White.copy(alpha = 0.4f)) }
        }
    }
}

/** Diálogo de solo lectura con contenido desplazable. */
@Composable
private fun InfoDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogBg,
        title = { Text(title, style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar", color = Accent) } },
    )
}

// ---------- Ajustes ----------

/** Nombre visible de una carpeta elegida (la parte final de su id de documento). */
private fun folderName(uri: String?): String? = uri?.let {
    runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(it)).substringAfter(':').ifEmpty { "raíz" } }.getOrNull()
}

@Composable
private fun MindSettings(settings: Settings, noteVault: String?, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var vault by remember { mutableStateOf(settings.mindVault ?: "") }
    var reminders by remember { mutableStateOf(settings.mindReminders) }
    var onWallpaper by remember { mutableStateOf(settings.mindOnWallpaper) }
    var tree by remember { mutableStateOf(settings.mindTreeUri) }
    val access = remember(tree) { MindNotes.hasAccess(context) }
    val canNotify = remember(reminders) { pe.aura.wallpaper.sleep.SleepNotifier.canNotify(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch(Dispatchers.IO) { MindAlarms.reschedule(context) }
    }
    // Carpeta de Mente: solo lectura (la escritura sigue siendo la nota de respuestas de la carpeta sincronizada).
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val cr = context.contentResolver
        settings.mindTreeUri?.takeIf { it != uri.toString() && it != settings.syncTreeUri }?.let { old ->
            runCatching { cr.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        runCatching { cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            .onFailure { toast(context, "No se pudo guardar el permiso de la carpeta"); return@rememberLauncherForActivityResult }
        settings.mindTreeUri = uri.toString()
        tree = uri.toString()
        onChanged()
    }

    Section("Carpeta de Mente") {
        Text(
            if (tree != null && access) "Carpeta: ${folderName(tree)}" else "Sin acceso a la carpeta de Mente",
            style = body(), color = if (tree != null && access) Color.White else MindWarn,
        )
        Hint("Elige la carpeta «Mente» de tu bóveda (o la bóveda entera) para ver cada reto y modelo con su nota completa, en vivo. Solo lectura.")
        Button(onClick = { pickTree.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
            Text(if (tree == null) "Elegir carpeta" else "Cambiar carpeta", style = body())
        }
    }

    Section("Ajustes de Mente") {
        OutlinedTextField(
            value = vault,
            onValueChange = { vault = it; settings.mindVault = it.trim().ifEmpty { null }; onChanged() },
            singleLine = true,
            label = { Text("Bóveda de Obsidian") },
            placeholder = { Text(noteVault ?: "nombre de la bóveda") },
            textStyle = body().copy(color = Color.White),
            modifier = Modifier.fillMaxWidth(),
        )
        Hint("Vacío = el de la nota" + (noteVault?.let { " («$it»)" } ?: "") + ". Corrígelo si «Abrir en Obsidian» no encuentra la nota.")
        Hint("Enviar escribe en la nota «Mente — respuestas desde Aura» de la carpeta sincronizada (necesita el permiso de escritura, como Finanzas).")
        ToggleRow("Recordatorios los días del ejercicio", reminders) { on ->
            reminders = on
            settings.mindReminders = on
            if (on && Build.VERSION.SDK_INT >= 33 && !canNotify) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else scope.launch(Dispatchers.IO) { MindAlarms.reschedule(context) }
        }
        if (reminders && !canNotify) Text("Las notificaciones están desactivadas para Aura.", style = body().copy(fontSize = 13.sp), color = MindWarn)
        Hint("No avisa en días con agenda propia ni si ese día ya pediste o evaluaste un reto.")
        ToggleRow("Mostrar el siguiente paso en el fondo", onWallpaper) {
            onWallpaper = it
            settings.mindOnWallpaper = it
        }
    }
}

private fun fmt1(x: Double): String = if (x % 1.0 == 0.0) x.toInt().toString() else String.format(ES, "%.1f", x)
