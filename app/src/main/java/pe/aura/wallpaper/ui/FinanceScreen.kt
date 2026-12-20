package pe.aura.wallpaper.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.finance.Entry
import pe.aura.wallpaper.finance.ExtraIncome
import pe.aura.wallpaper.finance.WalletConfig
import pe.aura.wallpaper.finance.WalletLogic
import pe.aura.wallpaper.finance.WalletStore
import pe.aura.wallpaper.finance.WeekMode
import pe.aura.wallpaper.finance.Whim
import pe.aura.wallpaper.finance.WhimLogic
import pe.aura.wallpaper.finance.WhimRepository
import pe.aura.wallpaper.finance.WhimWriter
import pe.aura.wallpaper.finance.FinanceAlarms
import pe.aura.wallpaper.finance.FinanceLogic
import pe.aura.wallpaper.finance.FinanceOps
import pe.aura.wallpaper.finance.FinancePlan
import pe.aura.wallpaper.finance.FinanceRepository
import pe.aura.wallpaper.finance.FinanceState
import pe.aura.wallpaper.finance.FinanceVault
import pe.aura.wallpaper.finance.Income
import pe.aura.wallpaper.finance.Kind
import pe.aura.wallpaper.finance.LedgerWriter
import pe.aura.wallpaper.finance.Money
import pe.aura.wallpaper.finance.PlanUnit
import pe.aura.wallpaper.sync.SyncCore
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Warn = Color(0xFFFFB4A8)
private val Dim = Color.White.copy(alpha = 0.5f)

/** Lo que se abre al tocar una fila: el detalle de una bolsa, de un grupo o de un ítem con varias fechas. */
private sealed interface Detail {
    data class Units(val title: String, val units: List<PlanUnit>) : Detail
}

@Composable
fun FinanceScreen(settings: Settings, version: Int, financeVersion: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { FinanceRepository(context) }
    val today = LocalDate.now()

    var plan by remember { mutableStateOf<FinancePlan?>(null) }
    var state by remember { mutableStateOf<FinanceState?>(null) }
    var vaultNewer by remember { mutableStateOf<FinanceState?>(null) }
    var ledgerVersion by remember { mutableIntStateOf(0) }
    var whimTick by remember { mutableIntStateOf(0) }

    // Releer al sincronizar (version) y comparar con el registro de la bóveda.
    LaunchedEffect(version, financeVersion) {
        val (p, s, v) = withContext(Dispatchers.IO) {
            val p = repo.plan(settings.financeWeekMode)
            val s = p?.let { repo.state(it) }
            val v = if (p != null && s != null) FinanceVault.read(context, p) else null
            Triple(p, s, v)
        }
        plan = p
        state = s
        // Caprichos: si la nota del mes tiene registros que no están en el celular (p. ej. tras reinstalar), traerlos.
        if (withContext(Dispatchers.IO) { runCatching { WhimWriter.importMonth(context, java.time.YearMonth.now()) }.getOrDefault(0) } > 0) whimTick++
        if (v != null && s != null && v.mes == s.mes && v.updatedAt > s.updatedAt + 1_000) vaultNewer = v
    }
    // Al salir de la pantalla: escribir el registro pendiente.
    DisposableEffect(Unit) {
        onDispose {
            LedgerWriter.flush(context)
            WhimWriter.flush(context)
        }
    }

    fun update(transform: (FinanceState) -> FinanceState) {
        val current = state ?: return
        val next = transform(current)
        state = next
        scope.launch {
            val saved = withContext(Dispatchers.IO) { repo.saveState(next) }
            state = saved
            LedgerWriter.request(context)
            ledgerVersion++
        }
    }

    val p = plan
    val s = state
    if (p == null || s == null) {
        Section("Finanzas") {
            Hint(
                "Crea en tu bóveda una nota cuyo nombre contenga «${SyncCore.FINANCE_MARKER}» con un bloque json " +
                    "(ver README) y elige su carpeta en Fondo → Sincronización. Aura la leerá sola.",
            )
        }
        return
    }

    val units = remember(p, s) { FinanceLogic.units(p, s) }
    val projection = remember(p, s) { FinanceLogic.projection(p, s, today) }
    val disponible = FinanceLogic.disponible(p, units, s)
    val resto = FinanceLogic.resto(p, units, s)
    val monthName = p.mes.format(DateTimeFormatter.ofPattern("MMMM", ES))

    var detail by remember { mutableStateOf<Detail?>(null) }
    var realFor by remember { mutableStateOf<Entry?>(null) }
    var receiving by remember { mutableStateOf<Income?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingIncome by remember { mutableStateOf<ExtraIncome?>(null) }
    var incomesOpen by remember { mutableStateOf(false) }

    // ---------- Mes nuevo ----------
    FinanceRepository.missingMonth(p, today)?.let { missing ->
        val name = missing.format(DateTimeFormatter.ofPattern("MMMM", ES))
        Section("Sin plan para $name") {
            Hint("La nota «${SyncCore.FINANCE_MARKER}» sigue en $monthName. Actualízala en la bóveda o copia el plan (respeta «hasta», todo queda pendiente).")
            Button(onClick = {
                scope.launch {
                    val copied = withContext(Dispatchers.IO) { repo.copyTo(missing) }
                    plan = copied?.withDefaultWeeks(settings.financeWeekMode)
                    state = copied?.withDefaultWeeks(settings.financeWeekMode)?.let { repo.state(it) }
                    LedgerWriter.request(context)
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text("Copiar $monthName", style = body()) }
        }
    }

    // ---------- Caprichos de hoy (billetera semanal) ----------
    CaprichosArea(settings, p, version, financeVersion, whimTick) { whimTick++ }

    // ---------- Resumen ----------
    Section("Presupuesto $monthName") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val extra = FinanceLogic.extraReceived(p, s)
            Text(
                "Presupuesto" + if (extra > 0) " (+ ${Money.pen(extra)} extra)" else "",
                style = body(), color = Color.White, modifier = Modifier.weight(1f),
            )
            Text(Money.pen(FinanceLogic.presupuesto(p, s)), style = body().copy(fontSize = 20.sp), color = Color.White)
        }
        val next = FinanceLogic.nextIncome(p, s)
        Text(
            "Disponible hoy ${Money.pen(disponible)}" + (next?.let { " · próximo ingreso: ${it.nombre} ${FinanceLogic.incomeLabel(p, it)}" } ?: ""),
            style = body(), color = Color.White,
        )
        projection?.let { pr ->
            Text("Saldo mínimo del mes: ${Money.pen(pr.minBalance)} (${Money.day(pr.minDate)})", style = body(), color = Dim)
            pr.alert?.let { a ->
                val until = a.incomeName?.let { "hasta que llegue «$it» (${Money.day(a.incomeDate!!)})" } ?: "hasta fin de mes"
                Text("⚠ El ${Money.day(a.date)} te faltarían ${Money.pen(a.shortfall)} $until.", style = body(), color = Warn)
            }
        }
    }

    // ---------- Ingresos (plegable) ----------
    val received = p.ingresos.count { it.id in s.incomes }
    Section("Ingresos · $received/${p.ingresos.size}" + if (s.extraIncomes.isNotEmpty()) " · ${s.extraIncomes.size} extra" else "") {
        TextButton(onClick = { incomesOpen = !incomesOpen }) {
            Text(if (incomesOpen) "Ocultar ▴" else "Ver ingresos ▾", style = body(), color = Accent)
        }
        if (incomesOpen) p.ingresos.forEach { inc ->
            val r = s.incomes[inc.id]
            CheckRow(
                checked = r != null,
                onCheck = { on -> if (on) receiving = inc else update { FinanceOps.unreceive(it, inc.id) } },
                title = inc.nombre + (inc.cuenta?.let { " ($it)" } ?: ""),
                subtitle = r?.let { "Recibido el ${Money.day(it.date)}" } ?: FinanceLogic.incomeLabel(p, inc),
                amount = r?.let { Money.pen(it.amount) }
                    ?: inc.monto?.let { (if (inc.variable) "~" else "") + Money.pen(it) } ?: "monto ?",
            )
        }
        if (incomesOpen) {
            s.extraIncomes.forEach { x ->
                ExtraIncomeRow(
                    x = x, pen = FinanceLogic.extraPen(p, x),
                    onToggle = { on -> update { FinanceOps.updateExtraIncome(it, x.copy(received = on)) } },
                    onEdit = { editingIncome = x },
                )
            }
            TextButton(onClick = { editingIncome = NEW_INCOME }) { Text("+ Añadir ingreso", style = body(), color = Accent) }
        }
    }

    // ---------- Semanales: la semana actual de cada bolsa ----------
    val bags = units.filter { it.kind == Kind.SEMANAL }
    if (bags.isNotEmpty()) {
        val w = FinanceLogic.currentWeek(bags.first(), today)?.week
        val title = w?.let { "Semana ${it.index} · ${FinanceLogic.weekLabel(it)}" } ?: "Semanales"
        Section(title) {
            // Total de la semana: el usuario transfiere un solo monto semanal.
            val weekEntries = FinanceLogic.currentWeekEntries(units, today)
            if (weekEntries.size > 1 && w != null) {
                val done = weekEntries.count { FinanceLogic.isChecked(it, s) }
                val tri = when (done) {
                    0 -> ToggleableState.Off
                    weekEntries.size -> ToggleableState.On
                    else -> ToggleableState.Indeterminate
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TriStateCheckbox(
                        state = tri,
                        onClick = { update { FinanceOps.toggleAll(it, weekEntries, done != weekEntries.size, today) } },
                        colors = CheckboxDefaults.colors(checkedColor = Accent),
                    )
                    Text(
                        "Esta semana (${Money.dow(w.start)} ${w.start.dayOfMonth} – ${Money.dow(w.end)} ${w.end.dayOfMonth})",
                        style = body(), color = Color.White, modifier = Modifier.weight(1f),
                    )
                    Text(Money.pen(weekEntries.sumOf { FinanceLogic.amount(it, s) }), style = body().copy(fontSize = 18.sp), color = Color.White)
                }
            }
            bags.forEach { bag ->
                val e = FinanceLogic.currentWeek(bag, today) ?: return@forEach
                val over = FinanceLogic.weeksOverPlan(bag, s)
                EntryRow(
                    entry = e, state = s,
                    title = bag.nombre + (bag.cuenta?.let { " ($it)" } ?: ""),
                    subtitle = if (over >= 2) "$over semanas sobre lo planeado: sube el semanal" else null,
                    onToggle = { on -> update { FinanceOps.toggle(it, e, on, today) } },
                    onClick = { detail = Detail.Units(bag.nombre, listOf(bag)) },
                    onLongClick = { realFor = e },
                )
            }
            Hint("Toca una bolsa para ver las semanas del mes. Mantén presionado para registrar otro monto.")
            if (p.semanal.any { !it.semanasExplicit }) {
                var mode by remember { mutableStateOf(settings.financeWeekMode) }
                Text("Semanas (la nota no lo indica):", style = body().copy(fontSize = 13.sp), color = Dim)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(WeekMode.DIA1 to "Del día 1", WeekMode.LUNES to "Lunes a domingo").forEachIndexed { i, (m, label) ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = {
                                mode = m
                                settings.financeWeekMode = m
                                settings.bumpFinanceVersion()
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                        ) { Text(label, style = body().copy(fontSize = 13.sp)) }
                    }
                }
            }
        }
    }

    // ---------- Grupos e ítems ----------
    val groups = p.grupos.map { g -> g to units.filter { it.groupId == g.id } }.filter { it.second.isNotEmpty() }
    val singles = units.filter { it.kind == Kind.ITEM }
    if (groups.isNotEmpty() || singles.isNotEmpty()) {
        Section("Pagos del mes") {
            groups.forEach { (g, us) ->
                AggregateRow(
                    title = g.nombre, units = us, state = s,
                    onToggleAll = { on -> update { FinanceOps.toggleAll(it, us.flatMap { u -> u.entries }, on, today) } },
                    onClick = { detail = Detail.Units(g.nombre, us) },
                )
            }
            singles.forEach { u -> UnitRow(p, u, s, today, ::update, { detail = Detail.Units(u.nombre, listOf(u)) }, { realFor = it }) }
        }
    }

    // ---------- Otros ----------
    Section("Otros") {
        units.filter { it.kind == Kind.OTRO || it.kind == Kind.EXTRA }.forEach { u ->
            UnitRow(p, u, s, today, ::update, { detail = Detail.Units(u.nombre, listOf(u)) }, { realFor = it })
        }
        TextButton(onClick = { adding = true }) { Text("+ Añadir", style = body(), color = Accent) }
    }

    // ---------- Resto ----------
    Section("Resto $monthName") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Comprometido ${Money.pen(FinanceLogic.comprometido(units, s))}",
                style = body(), color = Dim, modifier = Modifier.weight(1f),
            )
            Text(
                Money.pen(resto) + if (resto < 0) "  ⚠" else "",
                style = body().copy(fontSize = 20.sp), color = if (resto < 0) Warn else Color.White,
            )
        }
    }

    // ---------- Registro y recordatorios ----------
    LedgerSection(settings, ledgerVersion + financeVersion)
    RemindersSection(settings)

    // ---------- Diálogos ----------
    (detail as? Detail.Units)?.let { d ->
        AlertDialog(
            onDismissRequest = { detail = null },
            containerColor = Color(0xFF1D1F26),
            title = { Text(d.title, style = body().copy(fontSize = 20.sp), color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    d.units.forEach { u ->
                        u.detalle?.let { Hint(it) }
                        if (u.usd != null) Hint("${u.nombre}: ${Money.usd(u.usd)} ~ ${Money.pen(u.total)}")
                        u.despuesDe?.let { id -> p.ingresos.firstOrNull { it.id == id } }?.let { inc ->
                            Hint("${u.nombre}: después de ${inc.nombre} (${Money.day(FinanceLogic.incomeDate(p, inc))})")
                        }
                        u.entries.forEach { e ->
                            EntryRow(
                                entry = e, state = s, title = e.label,
                                subtitle = e.week?.let { w -> "${w.start.dayOfMonth}–${w.end.dayOfMonth} · ${w.days} días" },
                                onToggle = { on -> update { FinanceOps.toggle(it, e, on, today) } },
                                onClick = { update { FinanceOps.toggle(it, e, !FinanceLogic.isChecked(e, it), today) } },
                                onLongClick = { realFor = e },
                            )
                        }
                        val over = FinanceLogic.weeksOverPlan(u, s)
                        if (u.kind == Kind.SEMANAL && over > 0) {
                            Text("$over semana(s) sobre lo planeado" + if (over > 2) " · sube el semanal" else "", style = body(), color = Warn)
                        }
                        if (u.kind == Kind.EXTRA) TextButton(onClick = { update { FinanceOps.removeExtra(it, u.id) }; detail = null }) {
                            Text("Quitar este gasto", color = Warn)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("Cerrar", color = Accent) } },
        )
    }

    realFor?.let { e ->
        AmountDialog(
            title = "Pagué otro monto",
            hint = "${e.label} · planificado ${Money.pen(e.planned)}",
            initial = s.reals[e.key],
            onDismiss = { realFor = null },
            onConfirm = { amount -> update { FinanceOps.setReal(it, e, amount, today) }; realFor = null },
            clearLabel = if (e.key in s.reals) "Quitar monto real" else null,
            onClear = { update { FinanceOps.clearReal(it, e.key) }; realFor = null },
        )
    }

    receiving?.let { inc ->
        AmountDialog(
            title = "Recibí: ${inc.nombre}",
            hint = if (inc.monto == null) "Escribe cuánto llegó." else "Confirma el monto que llegó.",
            initial = inc.monto,
            onDismiss = { receiving = null },
            onConfirm = { amount -> update { FinanceOps.receive(it, inc.id, amount, today) }; receiving = null },
        )
    }

    editingIncome?.let { x ->
        ExtraIncomeDialog(
            initial = x.takeIf { it !== NEW_INCOME },
            rate = p.tipoCambio,
            today = today,
            onDismiss = { editingIncome = null },
            onSave = { nombre, monto, usd, date, rec ->
                update {
                    if (x === NEW_INCOME) FinanceOps.addExtraIncome(it, nombre, monto, usd, date, rec)
                    else FinanceOps.updateExtraIncome(it, x.copy(nombre = nombre.trim(), monto = Money.round1(monto), usd = usd, date = date, received = rec))
                }
                editingIncome = null
            },
            onDelete = { update { FinanceOps.removeExtraIncome(it, x.id) }; editingIncome = null },
        )
    }

    if (adding) AddExtraDialog(
        rate = p.tipoCambio,
        onDismiss = { adding = false },
        onAdd = { name, amount, usd -> update { FinanceOps.addExtra(it, name, amount, usd) }; adding = false },
    )

    vaultNewer?.let { v ->
        AlertDialog(
            onDismissRequest = { vaultNewer = null },
            containerColor = Color(0xFF1D1F26),
            title = { Text("El registro de la bóveda es más nuevo", style = body().copy(fontSize = 20.sp), color = Color.White) },
            text = { Hint("Se editó en otro equipo después de tu último cambio en el celular. Elige cuál conservar (no se fusionan).") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { withContext(Dispatchers.IO) { repo.replaceState(v) }; state = v }
                    vaultNewer = null
                }) { Text("Usar el de la bóveda", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { vaultNewer = null; LedgerWriter.request(context) }) { Text("Mantener el del celular", color = Color.White.copy(alpha = 0.7f)) }
            },
        )
    }
}

// ---------- Filas ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: Entry, state: FinanceState, title: String, subtitle: String?,
    onToggle: (Boolean) -> Unit, onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val checked = FinanceLogic.isChecked(entry, state)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onToggle, colors = CheckboxDefaults.colors(checkedColor = Accent))
        Column(Modifier.weight(1f)) {
            Text(title, style = body(), color = if (checked) Dim else Color.White)
            subtitle?.let { Text(it, style = body().copy(fontSize = 12.sp), color = if (it.contains("sobre")) Warn else Dim) }
        }
        AmountText(entry.planned, state.reals[entry.key])
    }
}

@Composable
private fun CheckRow(checked: Boolean, onCheck: (Boolean) -> Unit, title: String, subtitle: String?, amount: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheck, colors = CheckboxDefaults.colors(checkedColor = Accent))
        Column(Modifier.weight(1f)) {
            Text(title, style = body(), color = Color.White)
            subtitle?.let { Text(it, style = body().copy(fontSize = 12.sp), color = Dim) }
        }
        Text(amount, style = body(), color = Color.White)
    }
}

/** Planificado tachado + real, si hay monto real. */
@Composable
private fun AmountText(planned: Double, real: Double?) {
    Text(
        buildAnnotatedString {
            if (real != null) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = Dim)) { append(Money.fmt(planned)) }
                append("  ")
                append(Money.pen(real))
            } else {
                append(Money.pen(planned))
            }
        },
        style = body(), color = Color.White,
    )
}

/** Fila de un grupo (o de un ítem con varias fechas): casilla automática + (k/n) + ›. */
@Composable
private fun AggregateRow(title: String, units: List<PlanUnit>, state: FinanceState, onToggleAll: (Boolean) -> Unit, onClick: () -> Unit, subtitle: String? = null) {
    val entries = units.flatMap { it.entries }
    val done = entries.count { FinanceLogic.isChecked(it, state) }
    val total = Money.round1(units.sumOf { it.total } + entries.sumOf { e -> state.reals[e.key]?.let { it - e.planned } ?: 0.0 })
    val tri = when (done) {
        0 -> ToggleableState.Off
        entries.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state = tri, onClick = { onToggleAll(done != entries.size) }, colors = CheckboxDefaults.colors(checkedColor = Accent))
        Column(Modifier.weight(1f)) {
            Text(title, style = body(), color = if (tri == ToggleableState.On) Dim else Color.White)
            Text(subtitle ?: "$done/${entries.size}", style = body().copy(fontSize = 12.sp), color = Dim)
        }
        Text(Money.pen(total) + "  ›", style = body(), color = Color.White)
    }
}

@Composable
private fun UnitRow(
    plan: FinancePlan, u: PlanUnit, s: FinanceState, today: LocalDate,
    update: ((FinanceState) -> FinanceState) -> Unit, onOpen: () -> Unit, onReal: (Entry) -> Unit,
) {
    val after = u.despuesDe?.let { id -> plan.ingresos.firstOrNull { it.id == id } }
        ?.let { "después de ${it.nombre} (${Money.day(FinanceLogic.incomeDate(plan, it))})" }
    val usd = u.usd?.let { "${Money.usd(it)} ~ ${Money.pen(u.total)}" }
    val sub = listOfNotNull(u.cuenta, usd, after, if (u.kind == Kind.EXTRA) "añadido en la app" else null).joinToString(" · ").ifEmpty { null }
    if (u.entries.size > 1) {
        AggregateRow(
            title = u.nombre, units = listOf(u), state = s,
            onToggleAll = { on -> update { FinanceOps.toggleAll(it, u.entries, on, today) } },
            onClick = onOpen,
            subtitle = "${u.entries.count { FinanceLogic.isChecked(it, s) }}/${u.entries.size} · ${u.entries.size} × ${Money.fmt(u.entries.first().planned)}",
        )
    } else {
        val e = u.entries.single()
        EntryRow(
            entry = e, state = s, title = u.nombre, subtitle = sub,
            onToggle = { on -> update { FinanceOps.toggle(it, e, on, today) } },
            onClick = onOpen, onLongClick = { onReal(e) },
        )
    }
}

// ---------- Secciones auxiliares ----------

@Composable
private fun LedgerSection(settings: Settings, ledgerVersion: Int) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val canWrite = remember(ledgerVersion, refresh) { FinanceVault.canWrite(context) }
    val hasFolder = remember(ledgerVersion, refresh) { FinanceVault.hasFolder(context) }
    val time = remember(ledgerVersion, refresh) { settings.financeLedgerTime }
    val error = remember(ledgerVersion, refresh) { settings.financeLedgerError }
    val picker = rememberFolderPicker(settings) { refresh++; LedgerWriter.request(context) }

    Section("Registro en la bóveda") {
        when {
            !hasFolder -> Hint("Elige la carpeta de tu bóveda en Fondo → Sincronización para guardar el registro del mes.")
            !canWrite -> {
                Text(
                    "Para escribir «Finanzas — registro» Aura necesita permiso de escritura en la carpeta. " +
                        "Vuelve a elegirla (la misma) y acepta: Aura solo escribe esa nota, nunca «${SyncCore.FINANCE_MARKER}».",
                    style = body().copy(fontSize = 13.sp), color = Warn,
                )
                Button(onClick = { picker.launch(null) }, colors = subtleButton()) { Text("Volver a elegir la carpeta", style = body()) }
            }
            else -> {
                if (time > 0) Hint("Última escritura: " + java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm", ES)))
                error?.let { Text(it, style = body().copy(fontSize = 13.sp), color = Warn) }
                Hint("Se actualiza como máximo una vez por minuto tras tus cambios y al salir de esta pantalla.")
            }
        }
    }
}

@Composable
private fun RemindersSection(settings: Settings) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(settings.financeReminders) }
    val scope = rememberCoroutineScope()
    fun enable() {
        on = true; settings.financeReminders = true
        scope.launch(Dispatchers.IO) { FinanceAlarms.reschedule(context) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enable() }
    Section("Recordatorios") {
        ToggleRow("Avisarme a las 9:00 los pagos del día", on) { v ->
            if (v) {
                if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else enable()
            } else {
                on = false; settings.financeReminders = false
                scope.launch(Dispatchers.IO) { FinanceAlarms.reschedule(context) }
            }
        }
        Hint("Ejemplo: «Hoy: Inversión (Banco B) S/ 250» o «Hoy vencen 3 pagos». También el día de cada ingreso.")
    }
}

// ---------- Diálogos ----------

@Composable
private fun AmountDialog(
    title: String, hint: String, initial: Double?, onDismiss: () -> Unit, onConfirm: (Double) -> Unit,
    clearLabel: String? = null, onClear: () -> Unit = {},
) {
    var text by remember { mutableStateOf(initial?.let { Money.fmt(it).replace(" ", "") } ?: "") }
    val value = Money.parseInput(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1D1F26),
        title = { Text(title, style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(hint)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text("Monto en S/") }, textStyle = body().copy(color = Color.White),
                    // Teclado numérico y "listo" guarda: un toque.
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { value?.takeIf { it >= 0 }?.let(onConfirm) }),
                )
                if (clearLabel != null) TextButton(onClick = onClear) { Text(clearLabel, color = Warn) }
            }
        },
        confirmButton = { TextButton(enabled = value != null && value >= 0, onClick = { onConfirm(value!!) }) { Text("Guardar", color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
    )
}

@Composable
private fun AddExtraDialog(rate: Double?, onDismiss: () -> Unit, onAdd: (String, Double, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var usd by remember { mutableStateOf(false) }
    val value = Money.parseInput(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1D1F26),
        title = { Text("Añadir gasto", style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nombre") }, textStyle = body().copy(color = Color.White))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = amount, onValueChange = { amount = it }, singleLine = true, label = { Text("Monto") },
                        textStyle = body().copy(color = Color.White), modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    SingleChoiceSegmentedButtonRow {
                        listOf(false to "S/", true to "US$").forEachIndexed { i, (isUsd, label) ->
                            SegmentedButton(
                                selected = usd == isUsd, onClick = { usd = isUsd },
                                shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                            ) { Text(label) }
                        }
                    }
                }
                if (usd && value != null) {
                    Hint(if (rate != null) "${Money.usd(value)} ~ ${Money.pen(FinanceLogic.toPen(value, true, rate))}" else "La nota no tiene «tipoCambio»: se contará como 0.")
                }
                Hint("Se guarda en la app y en el registro, no en la nota del plan.")
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && value != null && value > 0, onClick = { onAdd(name, value!!, usd) }) { Text("Añadir", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
    )
}

/** Marcador para "+ Añadir ingreso" (no se guarda). */
private val NEW_INCOME = ExtraIncome("", "", 0.0, date = LocalDate.MIN)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExtraIncomeRow(x: ExtraIncome, pen: Double, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onEdit, onLongClick = onEdit),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = x.received, onCheckedChange = onToggle, colors = CheckboxDefaults.colors(checkedColor = Accent))
        Column(Modifier.weight(1f)) {
            Text(x.nombre, style = body(), color = Color.White)
            Text(
                (if (x.received) "Recibido el " else "Esperado el ") + Money.day(x.date) + " · extra",
                style = body().copy(fontSize = 12.sp), color = Dim,
            )
        }
        Text((if (x.usd) "${Money.usd(x.monto)} ~ " else "") + Money.pen(pen), style = body(), color = Color.White)
    }
}

@Composable
private fun ExtraIncomeDialog(
    initial: ExtraIncome?, rate: Double?, today: LocalDate, onDismiss: () -> Unit,
    onSave: (String, Double, Boolean, LocalDate, Boolean) -> Unit, onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.nombre ?: "") }
    var amount by remember { mutableStateOf(initial?.let { Money.fmt(it.monto).replace("\u00A0", "") } ?: "") }
    var usd by remember { mutableStateOf(initial?.usd ?: false) }
    var date by remember { mutableStateOf(initial?.date ?: today) }
    var received by remember { mutableStateOf(initial?.received ?: true) }
    val value = Money.parseInput(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1D1F26),
        title = { Text(if (initial == null) "Añadir ingreso" else "Editar ingreso", style = body().copy(fontSize = 20.sp), color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nombre") }, textStyle = body().copy(color = Color.White))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = amount, onValueChange = { amount = it }, singleLine = true, label = { Text("Monto") },
                        textStyle = body().copy(color = Color.White), modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    SingleChoiceSegmentedButtonRow {
                        listOf(false to "S/", true to "US$").forEachIndexed { i, (isUsd, label) ->
                            SegmentedButton(
                                selected = usd == isUsd, onClick = { usd = isUsd },
                                shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                            ) { Text(label) }
                        }
                    }
                }
                if (usd && value != null) {
                    Hint(if (rate != null) "${Money.usd(value)} ~ ${Money.pen(FinanceLogic.toPen(value, true, rate))}" else "La nota no tiene «tipoCambio»: se contará como 0.")
                }
                TextButton(onClick = {
                    android.app.DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
                }) { Text("Fecha: ${Money.day(date)}", style = body(), color = Accent) }
                ToggleRow("Ya lo recibí", received) { received = it }
                Hint("Recibido: suma al disponible y al presupuesto del mes. Pendiente: solo entra en la proyección. No se escribe en la nota del plan.")
                if (initial != null) TextButton(onClick = onDelete) { Text("Borrar ingreso", color = Warn) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && value != null && value > 0, onClick = { onSave(name, value!!, usd, date, received) }) {
                Text("Guardar", color = Accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = Color.White.copy(alpha = 0.7f)) } },
    )
}

/**
 * "Caprichos de hoy": cuánto se puede gastar hoy sin quedarse corto para los necesarios de la semana.
 * Se recalcula con la hora cada vez que se abre la pantalla. Solo se guarda el último saldo (sin historial).
 */
/**
 * Caprichos: "Caprichos de hoy" (billetera, si el plan la trae) con el botón «Registrar capricho» y
 * la tarjeta "¿Valió la pena?". Con "caprichosRegistro.activo": false solo queda la billetera.
 */
@Composable
private fun CaprichosArea(settings: Settings, p: FinancePlan, version: Int, financeVersion: Int, whimTick: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { WhimRepository(context) }
    val cfg = p.caprichos
    val whims = remember(whimTick, version) { repo.all() }
    val month = java.time.YearMonth.now()
    var editing by remember { mutableStateOf<Whim?>(null) }
    var creating by remember { mutableStateOf(false) }
    val register: (() -> Unit)? = if (cfg.activo) ({ creating = true }) else null

    p.wallet?.let { WalletCard(settings, it, version, whims, register) }
        ?: register?.let { r -> Section("Caprichos") { RegisterWhimButton(r) } }
    if (cfg.activo) {
        val summary = remember(whims, cfg, month) { WhimLogic.summary(whims, month, cfg) }
        WorthItCard(summary, WhimLogic.ofMonth(whims, month), remember(financeVersion) { settings.whimLedgerError }) { editing = it }
    }

    if (creating || editing != null) {
        val old = editing
        WhimDialog(
            cfg, old,
            onDismiss = { creating = false; editing = null },
            onSave = { w ->
                creating = false; editing = null
                scope.launch {
                    withContext(Dispatchers.IO) { repo.upsert(w) }
                    WhimWriter.request(context, *listOfNotNull(w.month(), old?.month()).distinct().toTypedArray())
                    onChanged()
                    // Mismo día y billetera con saldo: cuánto queda hoy para caprichos.
                    if (w.fecha == LocalDate.now()) leftTodayLine(context, settings, withContext(Dispatchers.IO) { repo.all() })?.let { toast(context, it) }
                }
            },
            onDelete = { w ->
                creating = false; editing = null
                scope.launch {
                    withContext(Dispatchers.IO) { repo.delete(w.id) }
                    WhimWriter.request(context, w.month())
                    onChanged()
                }
            },
        )
    }
}

/** "Quedan S/ 12 para caprichos hoy" (o cuánto te pasaste); null si no hay billetera con saldo. */
private fun leftTodayLine(context: android.content.Context, settings: Settings, whims: List<Whim>): String? {
    val r = WalletStore.result(context) ?: return null
    val (_, at) = settings.walletBalance() ?: return null
    val now = java.time.LocalDateTime.now()
    val enteredAt = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), java.time.ZoneId.systemDefault())
    val left = WhimLogic.leftToday(r.caprichosHoy, whims, enteredAt, now)
    return if (left >= 0) "Quedan ${Money.pen(left)} para caprichos hoy" else "Te pasaste ${Money.pen(-left)} del tope de hoy"
}

@Composable
private fun WalletCard(settings: Settings, cfg: WalletConfig, version: Int, whims: List<Whim>, onRegister: (() -> Unit)?) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var onWallpaper by remember { mutableStateOf(settings.walletOnWallpaper) }
    val r = remember(tick, version) { WalletStore.result(context) }
    val left = remember(tick, version, whims) { if (r != null && whims.any { it.fecha == LocalDate.now() }) leftTodayLine(context, settings, whims) else null }

    Section("Caprichos de hoy") {
        if (r == null) {
            Hint("Ingresa el saldo de «${cfg.nombre}» para saber cuánto puedes gastar hoy en caprichos.")
        } else {
            val est = if (r.estimated) "~" else ""
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cfg.nombre, style = body().copy(fontSize = 13.sp), color = Dim, modifier = Modifier.weight(1f))
                Text(est + Money.pen(r.caprichosHoy), style = body().copy(fontSize = 26.sp), color = if (r.shortfall != null) Warn else Accent)
            }
            val end = WalletLogic.weekEnd(LocalDate.now(), cfg.semanas)
                .format(DateTimeFormatter.ofPattern("EEEE", ES))
            Text(
                "Saldo $est${Money.pen(r.balance)} · necesarios hasta el $end ${Money.pen(r.pending)} · " +
                    if (r.days == 1) "1 día" else "${r.days} días",
                style = body(), color = Color.White,
            )
            if (r.estimated) {
                Text("Saldo estimado: ya pasó la hora de algún necesario desde que lo ingresaste. Actualiza tu saldo.", style = body().copy(fontSize = 13.sp), color = Dim)
            }
            r.shortfall?.let { Text("⚠ Te faltan ${Money.pen(it)} para los necesarios de la semana.", style = body(), color = Warn) }
            Text(
                if (r.todayLeft.isEmpty()) "Hoy: sin necesarios pendientes"
                else "Hoy: " + r.todayLeft.joinToString(" · ") { "${it.nombre} ${Money.fmt(it.monto)} a las ${it.hora}" },
                style = body().copy(fontSize = 13.sp), color = Dim,
            )
        }
        left?.let { Text("Con lo registrado hoy: ${it.replaceFirstChar(Char::lowercase)}", style = body().copy(fontSize = 13.sp), color = Accent) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            onRegister?.let { RegisterWhimButton(it) }
            Button(
                onClick = { editing = true },
                colors = if (onRegister != null) subtleButton() else ButtonDefaults.buttonColors(containerColor = Accent),
            ) { Text("Actualizar saldo", style = body()) }
        }
        ToggleRow("Mostrar «Caprichos hoy» en el fondo", onWallpaper) {
            onWallpaper = it
            settings.walletOnWallpaper = it
        }
    }

    if (editing) AmountDialog(
        title = "Saldo de ${cfg.nombre}",
        hint = "Escribe el saldo que ves ahora. Solo se guarda el último.",
        initial = null,
        onDismiss = { editing = false },
        onConfirm = { amount ->
            settings.setWalletBalance(Money.round1(amount))
            editing = false
            tick++
        },
    )
}
