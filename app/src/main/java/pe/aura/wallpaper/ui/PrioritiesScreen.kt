package pe.aura.wallpaper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.finance.Money
import pe.aura.wallpaper.priorities.Move
import pe.aura.wallpaper.priorities.MoveKind
import pe.aura.wallpaper.priorities.PrioritiesData
import pe.aura.wallpaper.priorities.PrioritiesLogic
import pe.aura.wallpaper.priorities.PrioritiesRepository
import pe.aura.wallpaper.priorities.PrioritiesWriter
import pe.aura.wallpaper.priorities.PriorityView
import pe.aura.wallpaper.priorities.StepView
import android.content.Intent
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.delay
import pe.aura.wallpaper.priorities.Status
import java.time.LocalDate
import java.time.LocalDateTime

private val PDim = Color.White.copy(alpha = 0.5f)

/** Desgloses abiertos por id de compromiso: se recuerdan mientras la app esté abierta (plegados por defecto). */
private object StepsExpanded {
    val open = mutableStateMapOf<String, Boolean>()

    /** Contenido desplegado por paso ("idCompromiso/clave del paso" o "destacado/…"). */
    val steps = mutableStateMapOf<String, Boolean>()
}

private fun statusColor(s: Status) = when (s) {
    Status.CUMPLIDA -> Color(0xFF8FD6A0)
    Status.A_TIEMPO -> Color(0xFF9CC8F2)
    Status.EN_RIESGO -> Color(0xFFF2C46B)
    Status.VENCIDA -> Color(0xFFFFA4A4)
    Status.SIN_META -> Color.White.copy(alpha = 0.6f)
}

/** Pestaña Prioridades: hasta 5 compromisos con fecha, su avance y la siguiente acción. */
@Composable
internal fun PrioritiesScreen(settings: Settings, version: Int) {
    val context = LocalContext.current
    val repo = remember { PrioritiesRepository(context) }
    var tick by remember { mutableIntStateOf(0) }
    var onWallpaper by remember { mutableStateOf(settings.prioritiesOnWallpaper) }
    var adding by remember { mutableStateOf<PriorityView?>(null) }
    var finishing by remember { mutableStateOf<PriorityView?>(null) }

    // Al abrir: trae los movimientos de "Prioridades — registro" que no estén aquí (p. ej. tras reinstalar).
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { runCatching { PrioritiesWriter.importFromVault(context) }.getOrDefault(0) } > 0) tick++
    }
    DisposableEffect(Unit) { onDispose { PrioritiesWriter.flush(context) } }

    val today = LocalDate.now()
    val data: PrioritiesData? = remember(version, tick) { repo.data(today) }
    val views = remember(version, tick) { data?.let { PrioritiesLogic.views(it, repo.moves(), today) } ?: emptyList() }

    fun save(m: Move) {
        repo.add(m)
        settings.bumpPrioritiesVersion()
        PrioritiesWriter.request(context)
        tick++
    }

    fun record(v: PriorityView, kind: MoveKind, nota: String? = null) = save(Move.new(v.p.id, kind, LocalDateTime.now(), nota))

    if (data == null) {
        Section("Prioridades") {
            Hint(
                "Aún no hay compromisos. Crea en tu bóveda una nota cuyo nombre contenga «Prioridades — JSON» con un bloque ```json " +
                    "(formato en el README) y sincroniza desde la pestaña Fondo o deslizando hacia abajo.",
            )
        }
        return
    }

    if (data.omitidas > 0 || data.invalidas > 0) {
        Section("Aviso") {
            if (data.omitidas > 0) {
                Text(
                    "La nota trae ${data.prioridades.size + data.omitidas} compromisos; Aura muestra máximo ${PrioritiesData.MAX} " +
                        "(los de fecha más cercana). Quedaron fuera ${data.omitidas}.",
                    style = body(), color = statusColor(Status.EN_RIESGO),
                )
            }
            if (data.invalidas > 0) {
                Text("${data.invalidas} elemento(s) sin id, título o fecha válidos se ignoraron.", style = body(), color = statusColor(Status.EN_RIESGO))
            }
        }
    }

    if (views.isEmpty()) Section("Prioridades") { Hint("La nota no trae compromisos válidos.") }
    views.forEach { v ->
        PriorityCard(
            v,
            onPlus = { adding = v },
            onMinus = { record(v, MoveKind.RESTA) },
            onNext = { finishing = v },
            onStep = { st, hecho -> save(Move.step(v.p.id, st.texto, hecho, LocalDateTime.now())) },
        )
    }

    Section("Fondo") {
        ToggleRow("Mostrar la prioridad principal en el fondo", onWallpaper) {
            onWallpaper = it
            settings.prioritiesOnWallpaper = it
        }
        PrioritiesLogic.wallpaperLine(views)?.let { Hint(it) }
        data.actualizado?.let { Hint("Nota actualizada el ${Money.day(it)}: cuentan los movimientos registrados desde el día siguiente.") }
        settings.prioritiesLedgerError?.let { Hint("No se pudo escribir «Prioridades — registro»: $it") }
    }

    adding?.let { v ->
        NoteDialog(
            title = "+1 · ${v.p.titulo}",
            hint = "Nota opcional (p. ej. con quién o dónde).",
            confirm = "Sumar",
            onDismiss = { adding = null },
            onConfirm = { record(v, MoveKind.SUMA, it); adding = null },
        )
    }
    finishing?.let { v ->
        AlertDialog(
            onDismissRequest = { finishing = null },
            title = { Text("¿Hecha?", style = body().copy(fontSize = 20.sp)) },
            text = {
                Text(
                    "«${v.p.siguiente}» pasa al historial. La siguiente acción la define la nota «Prioridades — JSON» cuando Claude la actualice.",
                    style = body(),
                )
            },
            confirmButton = { TextButton(onClick = { record(v, MoveKind.HECHA, v.p.siguiente); finishing = null }) { Text("Marcar hecha", color = Accent) } },
            dismissButton = { TextButton(onClick = { finishing = null }) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
        )
    }
}

@Composable
private fun PriorityCard(v: PriorityView, onPlus: () -> Unit, onMinus: () -> Unit, onNext: () -> Unit, onStep: (StepView, Boolean) -> Unit) {
    val color = statusColor(v.status)
    Section(v.p.proyecto ?: "Compromiso") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.p.titulo, style = body().copy(fontSize = 19.sp), color = Color.White, modifier = Modifier.weight(1f))
            Spacer8()
            Text(
                PrioritiesLogic.statusLabel(v.status),
                style = body().copy(fontSize = 12.sp),
                color = Color.Black,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Text("${Money.day(v.p.fecha)} · ${PrioritiesLogic.daysText(v.daysLeft)}", style = body().copy(fontSize = 13.sp), color = PDim)
        v.p.meta?.let { meta ->
            ProgressBar((v.avance / meta).toFloat().coerceIn(0f, 1f), v.elapsed?.toFloat(), color)
        }
        Text(PrioritiesLogic.progressText(v), style = body(), color = Color.White)
        if (v.pasos.isNotEmpty()) StepsBlock(v, onStep)
        // En la principal, el primer paso pendiente con mensaje queda a mano aunque el desglose esté plegado.
        if (v.p.principal && StepsExpanded.open[v.p.id] != true) {
            PrioritiesLogic.firstPendingWithMessage(v)?.let { st ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(start = 4.dp, end = 10.dp, bottom = 8.dp),
                ) {
                    Text("Siguiente paso con mensaje", style = body().copy(fontSize = 12.sp), color = PDim, modifier = Modifier.padding(start = 12.dp, top = 8.dp))
                    StepRow(v, st, onStep, stateKey = "destacado/${v.p.id}/${st.key}", defaultOpen = true)
                }
            }
        }
        v.p.siguiente?.let { next ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !v.nextDone, onClick = onNext)
                    .background(Color.White.copy(alpha = 0.06f)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (v.nextDone) "✓" else "→", style = body(), color = if (v.nextDone) statusColor(Status.CUMPLIDA) else Accent)
                Spacer8()
                Text(
                    if (v.nextDone) "$next (hecha; espera la siguiente en la nota)" else next,
                    style = body().copy(fontSize = 14.sp),
                    color = if (v.nextDone) PDim else Color.White,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onMinus, colors = subtleButton(), enabled = v.avance > 0) { Text("−1", style = body()) }
            Button(onClick = onPlus, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Accent)) { Text("+1", style = body()) }
        }
    }
}

@Composable
private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))

/** Barra de avance con una marca en la fracción del plazo transcurrido. */
@Composable
private fun ProgressBar(progress: Float, elapsed: Float?, color: Color) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.1f))) {
        Box(Modifier.fillMaxWidth(progress).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
        if (elapsed != null && elapsed > 0f && elapsed < 1f) {
            Box(Modifier.fillMaxWidth(elapsed).height(10.dp), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.width(2.dp).height(10.dp).background(Color.White.copy(alpha = 0.8f)))
            }
        }
    }
}

@Composable
private fun NoteDialog(title: String, hint: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = body().copy(fontSize = 20.sp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(hint)
                OutlinedTextField(value = text, onValueChange = { text = it.take(80) }, singleLine = true, label = { Text("Nota") })
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim().ifEmpty { null }) }) { Text(confirm, color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
    )
}

/** "Pasos: 2 de 5" con un botón para desplegar el desglose; pendientes primero, hechos tachados al final. */
@Composable
private fun StepsBlock(v: PriorityView, onStep: (StepView, Boolean) -> Unit) {
    val open = StepsExpanded.open[v.p.id] == true
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { StepsExpanded.open[v.p.id] = !open }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Pasos: ${v.pasosHechos} de ${v.pasos.size}", style = body().copy(fontSize = 14.sp), color = Color.White, modifier = Modifier.weight(1f))
        Text(if (open) "Ocultar ▴" else "Ver ▾", style = body().copy(fontSize = 14.sp), color = Accent)
    }
    if (!open) return
    Column {
        PrioritiesLogic.stepsForDisplay(v.pasos).forEach { st -> StepRow(v, st, onStep, stateKey = "${v.p.id}/${st.key}") }
    }
}

/**
 * Un paso. Sin nada extra, la fila entera marca o desmarca (como en la 0.14). Con descripción, asunto o mensaje,
 * la casilla marca y tocar el texto despliega o pliega su contenido.
 */
@Composable
private fun StepRow(v: PriorityView, st: StepView, onStep: (StepView, Boolean) -> Unit, stateKey: String, defaultOpen: Boolean = false) {
    val expanded = StepsExpanded.steps[stateKey] ?: defaultOpen
    val textStyle = body().copy(fontSize = 14.sp, textDecoration = if (st.hecho) TextDecoration.LineThrough else null)
    val textColor = if (st.hecho) PDim else Color.White
    val rowMod = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
    Row(
        if (st.hasExtra) rowMod else rowMod.clickable { onStep(st, !st.hecho) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = st.hecho,
            onCheckedChange = { onStep(st, it) },
            colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = PDim, checkmarkColor = Color.Black),
        )
        if (!st.hasExtra) {
            Text(st.texto, style = textStyle, color = textColor)
        } else {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { StepsExpanded.steps[stateKey] = !expanded }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(st.texto, style = textStyle, color = textColor, modifier = Modifier.weight(1f))
                // Indicador discreto: el paso trae un mensaje listo.
                if (st.mensaje != null) Text("✉", style = body().copy(fontSize = 13.sp), color = Accent.copy(alpha = 0.8f), modifier = Modifier.padding(horizontal = 6.dp))
                Text(if (expanded) "▴" else "▾", style = body().copy(fontSize = 13.sp), color = PDim)
            }
        }
    }
    if (st.hasExtra && expanded) StepDetail(v, st, onStep)
}

/** Descripción, asunto y mensaje completo (seleccionable) con Copiar, Copiar asunto y Compartir. No envía nada solo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepDetail(v: PriorityView, st: StepView, onStep: (StepView, Boolean) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    // Tras copiar: aviso con la acción "Marcar hecho" (copiar no es enviar: nunca se marca solo).
    var copied by remember(st.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(8_000); copied = null } }

    Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        st.descripcion?.let { SelectionContainer { Text(it, style = body().copy(fontSize = 14.sp), color = Color.White.copy(alpha = 0.8f)) } }
        st.asunto?.let {
            SelectionContainer { Text("Asunto: $it", style = body().copy(fontSize = 14.sp), color = Color.White) }
        }
        st.mensaje?.let { msg ->
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)).padding(12.dp),
            ) {
                SelectionContainer { Text(msg, style = body().copy(fontSize = 14.sp), color = Color.White) }
            }
        }
        if (st.mensaje != null || st.asunto != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                st.mensaje?.let { msg ->
                    Button(onClick = { clipboard.setText(AnnotatedString(msg)); copied = "Mensaje copiado" }, colors = subtleButton()) {
                        Text("Copiar", style = body().copy(fontSize = 14.sp))
                    }
                }
                st.asunto?.let { subj ->
                    Button(onClick = { clipboard.setText(AnnotatedString(subj)); copied = "Asunto copiado" }, colors = subtleButton()) {
                        Text("Copiar asunto", style = body().copy(fontSize = 14.sp))
                    }
                }
                st.mensaje?.let { msg ->
                    Button(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg)
                        st.asunto?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
                        runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { toast(context, "No hay apps para compartir") }
                    }, colors = subtleButton()) {
                        Text("Compartir", style = body().copy(fontSize = 14.sp))
                    }
                }
            }
            if (PrioritiesLogic.hasPlaceholders(st.mensaje)) {
                Text("Completa lo que está entre [ ]", style = body().copy(fontSize = 13.sp), color = statusColor(Status.EN_RIESGO))
            }
        }
        copied?.let { what ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.12f)).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Copiado", style = body().copy(fontSize = 14.sp), color = Color.White, modifier = Modifier.weight(1f))
                if (!st.hecho) {
                    TextButton(onClick = { onStep(st, true); copied = null }) { Text("Marcar hecho", color = Accent) }
                } else {
                    TextButton(onClick = { copied = null }) { Text("OK", color = Accent) }
                }
            }
        }
    }
}
