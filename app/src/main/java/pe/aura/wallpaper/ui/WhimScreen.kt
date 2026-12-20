package pe.aura.wallpaper.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.aura.wallpaper.finance.Money
import pe.aura.wallpaper.finance.Whim
import pe.aura.wallpaper.finance.WhimConfig
import pe.aura.wallpaper.finance.WhimLogic
import pe.aura.wallpaper.finance.WhimSummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val WhimDim = Color.White.copy(alpha = 0.55f)
private val WhimWarn = Color(0xFFFFB4A8)

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    labelColor = Color.White.copy(alpha = 0.8f),
    selectedContainerColor = Accent.copy(alpha = 0.25f),
    selectedLabelColor = Color.White,
)

/** Chips de opción única; tocar el elegido lo quita. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceChips(options: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o == selected,
                onClick = { onSelect(if (o == selected) null else o) },
                label = { Text(o, style = body().copy(fontSize = 14.sp)) },
                colors = chipColors(),
            )
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = body().copy(fontSize = 13.sp), color = WhimDim)

/**
 * Formulario corto de un capricho (nuevo o para editar). Monto y disfrute son obligatorios;
 * fecha y hora se ponen solas (la fecha se puede cambiar).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhimDialog(
    cfg: WhimConfig,
    initial: Whim?,
    onDismiss: () -> Unit,
    onSave: (Whim) -> Unit,
    onDelete: (Whim) -> Unit,
) {
    val now = remember { LocalDateTime.now() }
    var amount by remember { mutableStateOf(initial?.let { Money.fmt(it.monto).replace(" ", "") } ?: "") }
    var category by remember { mutableStateOf(initial?.categoria) }
    var enjoy by remember { mutableStateOf(initial?.disfrute) }
    var slider by remember { mutableStateOf((initial?.disfrute ?: 5).toFloat()) }
    var withWhom by remember { mutableStateOf(initial?.conQuien) }
    var recall by remember { mutableStateOf(initial?.recordare) }
    var note by remember { mutableStateOf(initial?.nota ?: "") }
    var date by remember { mutableStateOf(initial?.fecha ?: now.toLocalDate()) }
    val time: LocalTime = initial?.hora ?: now.toLocalTime()
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    val value = Money.parseInput(amount)
    val problem = WhimLogic.problem(value, enjoy)
    LaunchedEffect(Unit) { if (initial == null) runCatching { focus.requestFocus() } }

    fun save() {
        Whim.create(
            value, category ?: "Otro", enjoy, date.atTime(time), withWhom, recall, note,
            id = initial?.id ?: java.util.UUID.randomUUID().toString().take(8),
        ).onSuccess(onSave)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1D1F26),
        title = { Text(if (initial == null) "Registrar capricho" else "Editar capricho", style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it }, singleLine = true,
                    label = { Text("Monto en S/") }, textStyle = body().copy(color = Color.White),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Label("Categoría")
                ChoiceChips(cfg.categorias, category) { category = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Disfrute")
                    Text(
                        enjoy?.let { "  $it/10" } ?: "  desliza para elegir",
                        style = body().copy(fontSize = if (enjoy == null) 13.sp else 18.sp),
                        color = if (enjoy == null) WhimWarn else Accent,
                    )
                }
                Slider(
                    value = slider,
                    onValueChange = { slider = it; enjoy = it.toInt().coerceIn(1, 10) },
                    valueRange = 1f..10f,
                    steps = 8,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )
                Label("Con quién")
                ChoiceChips(WhimConfig.WITH_WHOM, withWhom) { withWhom = it }
                Label("¿Lo recordaré en un mes?")
                ChoiceChips(listOf("Sí", "No"), recall?.let { if (it) "Sí" else "No" }) { recall = it?.let { v -> v == "Sí" } }
                OutlinedTextField(
                    value = note, onValueChange = { note = it.replace('\n', ' ') }, singleLine = true,
                    label = { Text("Nota (opcional)") }, textStyle = body().copy(color = Color.White),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { pickDate = true }) {
                    Text(
                        "Fecha: " + (if (date == LocalDate.now()) "hoy" else Money.day(date)) + " · ${time.format(DateTimeFormatter.ofPattern("HH:mm"))}  (cambiar)",
                        color = Accent, style = body(),
                    )
                }
                if (initial != null) TextButton(onClick = { if (confirmDelete) onDelete(initial) else confirmDelete = true }) {
                    Text(if (confirmDelete) "¿Borrar? Toca otra vez" else "Borrar registro", color = WhimWarn, style = body())
                }
            }
        },
        confirmButton = {
            TextButton(enabled = problem == null, onClick = ::save) { Text("Guardar", color = if (problem == null) Accent else WhimDim) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
    )

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("Listo", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancelar") } },
        ) { DatePicker(state) }
    }
}

/** Barra horizontal simple (0–1). */
@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.08f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

/** "¿Valió la pena?": resumen del mes y lista de registros (tocar uno para editarlo o borrarlo). */
@Composable
fun WorthItCard(summary: WhimSummary, monthWhims: List<Whim>, ledgerError: String?, onEdit: (Whim) -> Unit) {
    val monthName = summary.month.format(DateTimeFormatter.ofPattern("MMMM", ES))
    var listOpen by remember { mutableStateOf(false) }
    Section("¿Valió la pena? · $monthName") {
        if (summary.count == 0) {
            Hint("Aún no registras caprichos este mes. Usa «Registrar capricho»: toma menos de 15 segundos.")
            return@Section
        }
        Text(
            "${Money.pen(summary.total)} en ${summary.count} " + (if (summary.count == 1) "capricho" else "caprichos") +
                (summary.avgEnjoy?.let { " · disfrute promedio ${Money.fmt(it)}/10" } ?: ""),
            style = body(), color = Color.White,
        )
        if (!summary.enoughData) {
            Text(
                "Faltan datos: llevas ${summary.count} de ${WhimLogic.MIN_RECORDS} registros. Con menos, cualquier conclusión sería ruido.",
                style = body().copy(fontSize = 13.sp), color = WhimWarn,
            )
        } else {
            Label("Disfrute por cada S/ 10")
            val top = summary.byCategory.maxOfOrNull { it.per10 } ?: 1.0
            summary.byCategory.forEach { c ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.categoria, style = body(), color = Color.White, modifier = Modifier.weight(1f))
                        Text("${c.count} · ${Money.fmt(c.avgEnjoy)}/10 · ${Money.pen(c.avgCost)}  ", style = body().copy(fontSize = 12.sp), color = WhimDim)
                        Text(Money.fmt(c.per10), style = body(), color = Accent)
                    }
                    Bar((c.per10 / top).toFloat(), Accent.copy(alpha = 0.7f))
                }
            }
            Label("Curva por tramo de costo (S/)")
            summary.bands.forEach { b ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(b.label, style = body(), color = Color.White, modifier = Modifier.width(110.dp))
                        Text(if (b.count == 0) "sin datos" else "${b.count} reg.", style = body().copy(fontSize = 12.sp), color = WhimDim, modifier = Modifier.weight(1f))
                        if (b.flattens) Text("aquí se aplana  ", style = body().copy(fontSize = 12.sp), color = WhimWarn)
                        Text(b.avgEnjoy?.let { Money.fmt(it) } ?: "—", style = body(), color = if (b.flattens) WhimWarn else Accent)
                    }
                    Bar(((b.avgEnjoy ?: 0.0) / 10).toFloat(), if (b.flattens) WhimWarn else Color.White.copy(alpha = 0.45f))
                }
            }
            summary.flatBand?.let {
                Hint("Desde ${it.label} el disfrute sube menos de 1 punto frente al tramo anterior: gastar más ya casi no rinde.")
            }
            summary.rememberPct?.let { Text("Se recordarían en un mes: ${Money.fmt(it)} %", style = body(), color = Color.White) }
            if (summary.aloneAvg != null || summary.companyAvg != null) {
                Text(
                    "Solo: ${summary.aloneAvg?.let { Money.fmt(it) } ?: "—"} · acompañado: ${summary.companyAvg?.let { Money.fmt(it) } ?: "—"}",
                    style = body(), color = Color.White,
                )
            }
        }
        Row(Modifier.fillMaxWidth().clickable { listOpen = !listOpen }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Registros de $monthName (${monthWhims.size})", style = body(), color = Color.White, modifier = Modifier.weight(1f))
            Text(if (listOpen) "▾" else "▸", style = body(), color = Accent)
        }
        if (listOpen) monthWhims.sortedWith(compareByDescending<Whim> { it.fecha }.thenByDescending { it.hora }).forEach { w ->
            Row(Modifier.fillMaxWidth().clickable { onEdit(w) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${w.categoria} · ${w.disfrute}/10" + (w.conQuien?.let { " · $it" } ?: ""), style = body(), color = Color.White)
                    Text(
                        "${Money.day(w.fecha)} ${w.hora}" + (w.nota?.let { " · $it" } ?: ""),
                        style = body().copy(fontSize = 12.sp), color = WhimDim, maxLines = 1,
                    )
                }
                Text(Money.pen(w.monto), style = body(), color = Accent)
            }
        }
        ledgerError?.let { Text("No se pudo escribir la nota de caprichos: $it", style = body().copy(fontSize = 12.sp), color = WhimWarn) }
    }
}

/** Mes de un registro (para saber qué notas reescribir). */
fun Whim.month(): YearMonth = YearMonth.from(fecha)

/** Botón principal de registro (en "Caprichos de hoy"). */
@Composable
fun RegisterWhimButton(onClick: () -> Unit) {
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text("Registrar capricho", style = body()) }
}
