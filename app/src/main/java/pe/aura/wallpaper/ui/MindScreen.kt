package pe.aura.wallpaper.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.mind.Answer
import pe.aura.wallpaper.mind.BusinessModel
import pe.aura.wallpaper.mind.Challenge
import pe.aura.wallpaper.mind.Estado
import pe.aura.wallpaper.mind.Exercise
import pe.aura.wallpaper.mind.MindActions
import pe.aura.wallpaper.mind.MindAlarms
import pe.aura.wallpaper.mind.MindLocal
import pe.aura.wallpaper.mind.MindLogic
import pe.aura.wallpaper.mind.MindRepository
import pe.aura.wallpaper.mind.MindVault
import pe.aura.wallpaper.sync.SyncCore
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val MindWarn = Color(0xFFFFB4A8)
private val DialogBg = Color(0xFF1D1F26)
private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", ES)

private fun fmtDate(d: LocalDate?) = d?.format(DATE) ?: "sin fecha"

private fun estadoLabel(e: Estado) = when (e) {
    Estado.PENDIENTE -> "pendiente"
    Estado.RESPONDIDO -> "respondido"
    Estado.EVALUADO -> "evaluado"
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
    vault == null -> toast(context, "Falta el nombre de la bóveda (Ajustes de Mente)")
    note == null -> toast(context, "La nota no trae la ruta")
    !MindActions.openObsidian(context, vault, note) -> toast(context, "Instala Obsidian para abrir la nota")
    else -> Unit
}

/** Mente: progreso, reto actual (leer, responder y enviar), historial y ranking de modelos de negocio. */
@Composable
fun MindScreen(settings: Settings, version: Int) {
    val context = LocalContext.current
    var localTick by remember { mutableIntStateOf(0) }
    val state = remember(version) { MindRepository(context).state() }
    val local = remember { MindLocal(context.filesDir) }
    val answered = remember(version, localTick) { settings.mindAnswered }
    val sent = remember(version, localTick) { local.sent() }
    val vault = remember(version, localTick) { MindActions.vault(context, state) }

    if (state == null || (state.ejercicios.isEmpty() && state.mejoresModelos.isEmpty())) {
        Section("Mente") {
            Hint(
                "Crea en tu bóveda una nota cuyo nombre contenga «${SyncCore.MIND_MARKER}» con un bloque json " +
                    "(ver README). Claude la actualiza y Aura la lee sola.",
            )
        }
        MindSettings(settings, state?.vault) { localTick++ }
        return
    }

    state.ejercicios.forEach { ex ->
        Progress(ex)
        CurrentChallenge(ex, settings, local, answered, sent, vault) { localTick++ }
        History(ex, sent, vault)
    }
    if (state.mejoresModelos.isNotEmpty()) BestModels(state.mejoresModelos, vault)
    MindSettings(settings, state.vault) { localTick++ }
}

// ---------- Progreso ----------

@Composable
private fun Progress(ex: Exercise) {
    val evaluated = MindLogic.evaluated(ex)
    var selected by remember { mutableStateOf<Challenge?>(null) }
    Section(ex.nombre) {
        if (evaluated.isEmpty()) {
            Hint("Aún no hay retos evaluados.")
            return@Section
        }
        val shown = evaluated.takeLast(12)
        ScoreBars(shown.map { it.puntaje!!.coerceIn(0, 25) }) { selected = shown[it] }
        val avg = MindLogic.averageLast5(ex)
        Text(
            "Último: ${evaluated.last().puntaje}/25" + (avg?.let { " · promedio (últimos 5): ${fmt1(it)}" } ?: ""),
            style = body(), color = Color.White,
        )
        MindLogic.weakestAxis(ex)?.let { Text("Para la próxima: ${MindLogic.axisLabel(it)}", style = body(), color = MindWarn) }
        Hint("Toca una barra para ver sus cinco ejes.")
    }
    selected?.let { c ->
        InfoDialog(c.tema, onDismiss = { selected = null }) {
            Text("${fmtDate(c.fecha)} · ${c.puntaje}/25", style = body(), color = Color.White)
            Rubric(c, withReasons = false)
        }
    }
}

/** Barras de puntajes (0–25); al tocar una se informa su índice. */
@Composable
private fun ScoreBars(scores: List<Int>, onTap: (Int) -> Unit) {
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
            val h = (size.height * s / 25f).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = if (i == scores.lastIndex) Accent else Color.White.copy(alpha = 0.35f),
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
    }
}

// ---------- Reto actual ----------

@Composable
private fun CurrentChallenge(
    ex: Exercise,
    settings: Settings,
    local: MindLocal,
    answered: Set<String>,
    sent: Map<String, Answer>,
    vault: String?,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    var offerEvaluation by remember { mutableStateOf(false) }
    val c = MindLogic.last(ex)

    Section("Reto actual") {
        if (c == null) {
            Hint("Aún no hay retos.")
            Button(onClick = { copyPrompt(context, ex.promptNuevo, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                Text("Pedir reto nuevo", style = body())
            }
            return@Section
        }
        ChallengeHeader(c)
        when (MindLogic.view(ex, c, answered)) {
            Estado.PENDIENTE -> AnswerForm(ex, c, settings, local) {
                offerEvaluation = true
                onChanged()
            }
            Estado.RESPONDIDO -> {
                AnswerView(MindLogic.answerFor(c, sent))
                Button(onClick = { copyPrompt(context, ex.promptEvaluar, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                    Text("Copiar prompt de evaluación", style = body())
                }
            }
            Estado.EVALUADO -> {
                EvaluatedView(c, MindLogic.answerFor(c, sent))
                Button(onClick = { copyPrompt(context, ex.promptNuevo, ex.nombre) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                    Text("Pedir reto nuevo", style = body())
                }
            }
        }
        Button(onClick = { openNote(context, vault, c.nota) }, colors = subtleButton()) { Text("Abrir en Obsidian", style = body()) }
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
                }) { Text("Copiar «Evalúa mi reto de negocios»", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { offerEvaluation = false }) { Text("Luego", color = Color.White.copy(alpha = 0.7f)) } },
        )
    }
}

@Composable
private fun ChallengeHeader(c: Challenge) {
    Text(c.tema, style = body().copy(fontSize = 19.sp), color = Color.White)
    Hint("${fmtDate(c.fecha)} · ${estadoLabel(c.estado)}")
    c.tendencia?.let {
        Label("Tendencia")
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
        ) { Text(it, style = body(), color = Color.White.copy(alpha = 0.85f)) }
    }
    c.pregunta?.let {
        Label("Pregunta guía")
        Text(it, style = body().copy(fontSize = 16.sp), color = Accent)
    }
}

@Composable
private fun Label(text: String) =
    Text(text, style = body().copy(fontSize = 13.sp, fontWeight = FontWeight.Normal), color = Color.White.copy(alpha = 0.6f))

@Composable
private fun AnswerForm(ex: Exercise, c: Challenge, settings: Settings, local: MindLocal, onSent: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = MindLogic.localKey(ex, c)
    var draft by remember(key) { mutableStateOf(local.draft(key) ?: Answer()) }
    var sending by remember { mutableStateOf(false) }

    Answer.LABELS.forEachIndexed { i, label ->
        OutlinedTextField(
            value = draft.fields[i],
            onValueChange = { v ->
                draft = draft.with(i, v)
                local.saveDraft(key, draft) // borrador local: sobrevive a cerrar la app
            },
            label = { Text(label) },
            minLines = 2,
            textStyle = body().copy(color = Color.White),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (!draft.isComplete) Hint("Completa los seis campos para enviar. El borrador se guarda solo.")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            enabled = draft.isComplete && !sending,
            onClick = {
                sending = true
                val answer = Answer(
                    draft.cliente.trim(), draft.numeros.trim(), draft.momento.trim(),
                    draft.ventaja.trim(), draft.riesgo.trim(), draft.prueba.trim(),
                    enviado = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                )
                scope.launch(Dispatchers.IO) {
                    val result = MindVault.writeAnswer(context, c.id, answer)
                    result.onSuccess {
                        local.markSent(key, c.id, answer)
                        settings.mindAnswered = settings.mindAnswered + key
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

@Composable
private fun AnswerView(answer: Answer?) {
    if (answer == null || answer.isEmpty) {
        Hint("Tu respuesta aún no está en la nota.")
        return
    }
    Label("Tu respuesta")
    answer.texto?.takeIf { answer.fields.all(String::isBlank) }?.let { Text(it, style = body(), color = Color.White) }
    Answer.LABELS.zip(answer.fields).filter { it.second.isNotBlank() }.forEach { (label, v) ->
        Column {
            Text(label, style = body().copy(fontSize = 13.sp), color = Color.White.copy(alpha = 0.55f))
            Text(v, style = body(), color = Color.White)
        }
    }
}

@Composable
private fun EvaluatedView(c: Challenge, answer: Answer?) {
    AnswerView(answer)
    Label("Rúbrica" + (c.puntaje?.let { " · $it/25" } ?: ""))
    Rubric(c, withReasons = true)
    c.evaluacion?.realista?.let {
        Label("Versión realista")
        Text(it, style = body(), color = Color.White)
    }
    MindLogic.tipFor(c)?.let { Text("Para la próxima: $it", style = body(), color = MindWarn) }
}

/** Tabla de ejes: nombre, puntos (●○) y, si hay, el motivo. El eje más bajo va resaltado. */
@Composable
private fun Rubric(c: Challenge, withReasons: Boolean) {
    val rows = MindLogic.rubric(c)
    if (rows.isEmpty()) {
        Hint("La evaluación no trae ejes.")
        return
    }
    val weakest = MindLogic.weakestOf(c)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (axis, score, reason) ->
            val color = if (axis == weakest) MindWarn else Color.White
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(MindLogic.axisLabel(axis), style = body(), color = color, modifier = Modifier.weight(1f))
                    Text(score?.let { "●".repeat(it) + "○".repeat(5 - it) + "  $it/5" } ?: "—", style = body(), color = if (axis == weakest) MindWarn else Accent)
                }
                if (withReasons && reason != null) Text(reason, style = body().copy(fontSize = 13.sp), color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

// ---------- Historial ----------

@Composable
private fun History(ex: Exercise, sent: Map<String, Answer>, vault: String?) {
    val context = LocalContext.current
    val items = MindLogic.history(ex)
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Challenge?>(null) }
    Section("Historial") {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("${items.size} retos anteriores", style = body(), color = Color.White, modifier = Modifier.weight(1f))
            Text(if (open) "▾" else "▸", style = body(), color = Accent)
        }
        if (open) items.forEach { c ->
            Text(
                "${fmtDate(c.fecha)} · ${c.tema} · ${c.puntaje?.let { "$it/25" } ?: "—"} · ${estadoLabel(c.estado)}",
                style = body(), color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth().clickable { selected = c }.padding(vertical = 4.dp),
            )
        }
    }
    selected?.let { c ->
        InfoDialog(c.tema, onDismiss = { selected = null }, onObsidian = c.nota?.let { { openNote(context, vault, it) } }) {
            Hint("${fmtDate(c.fecha)} · ${estadoLabel(c.estado)}")
            c.pregunta?.let { Text(it, style = body(), color = Accent) }
            if (c.estado == Estado.EVALUADO) EvaluatedView(c, MindLogic.answerFor(c, sent)) else AnswerView(MindLogic.answerFor(c, sent))
        }
    }
}

// ---------- Mejores modelos de negocio ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BestModels(models: List<BusinessModel>, vault: String?) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<BusinessModel?>(null) }
    val rubros = MindLogic.rubros(models)

    Section("Mejores modelos de negocio") {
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
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { selected = m }
                    .padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${m.titulo}", style = body().copy(fontSize = 16.sp), color = Color.White, modifier = Modifier.weight(1f))
                    Text(m.puntaje?.let { "$it/25" } ?: "—", style = body(), color = Accent)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    m.rubros.forEach { Chip(it) }
                    Text(MindLogic.originLabel(m.origen), style = body().copy(fontSize = 12.sp), color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }

    selected?.let { m ->
        InfoDialog(
            m.titulo,
            onDismiss = { selected = null },
            onObsidian = m.nota?.let { { openNote(context, vault, it) } },
        ) {
            Hint(listOfNotNull(MindLogic.originLabel(m.origen), m.fecha?.let(::fmtDate), m.puntaje?.let { "$it/25" }).joinToString(" · "))
            m.resumen?.let { Text(it, style = body(), color = Color.White) }
            m.ejes.toSortedMap().forEach { (axis, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(MindLogic.axisLabel(axis), style = body(), color = Color.White, modifier = Modifier.weight(1f))
                    Text("●".repeat(v) + "○".repeat(5 - v), style = body(), color = Accent)
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String) = Text(
    text,
    style = body().copy(fontSize = 12.sp),
    color = Color.White,
    modifier = Modifier
        .clip(RoundedCornerShape(50))
        .background(Color.White.copy(alpha = 0.1f))
        .padding(horizontal = 8.dp, vertical = 3.dp),
)

/** Diálogo de solo lectura con contenido desplazable. */
@Composable
private fun InfoDialog(title: String, onDismiss: () -> Unit, onObsidian: (() -> Unit)? = null, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogBg,
        title = { Text(title, style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar", color = Accent) } },
        dismissButton = if (onObsidian == null) null else @Composable {
            TextButton(onClick = onObsidian) { Text("Abrir en Obsidian", color = Accent) }
        },
    )
}

// ---------- Ajustes ----------

@Composable
private fun MindSettings(settings: Settings, noteVault: String?, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var vault by remember { mutableStateOf(settings.mindVault ?: "") }
    var reminders by remember { mutableStateOf(settings.mindReminders) }
    var onWallpaper by remember { mutableStateOf(settings.mindOnWallpaper) }
    val canNotify = remember(reminders) { pe.aura.wallpaper.sleep.SleepNotifier.canNotify(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch(Dispatchers.IO) { MindAlarms.reschedule(context) }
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
