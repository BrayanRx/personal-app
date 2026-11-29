package pe.aura.wallpaper.finance

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class Week(val index: Int, val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(end)
}

enum class Kind { SEMANAL, GRUPO, ITEM, OTRO, EXTRA }

/** Una casilla del checklist. */
data class Entry(
    val key: String,
    val label: String,
    /** Monto planificado en soles (ya convertido y redondeado). */
    val planned: Double,
    val date: LocalDate?,
    val afterIncome: String? = null,
    val pagadoAntes: Boolean = false,
    val week: Week? = null,
)

/** Una línea del plan (bolsa semanal, ítem, ítem de grupo o extra) con sus casillas. */
data class PlanUnit(
    val id: String,
    val nombre: String,
    val kind: Kind,
    /** Total del mes en soles (planificado). */
    val total: Double,
    val entries: List<Entry>,
    val groupId: String? = null,
    val usd: Double? = null,
    val despuesDe: String? = null,
    val cuenta: String? = null,
    val detalle: String? = null,
)

data class FlowAlert(val date: LocalDate, val shortfall: Double, val incomeName: String?, val incomeDate: LocalDate?)

data class Projection(val minBalance: Double, val minDate: LocalDate, val alert: FlowAlert?)

/** Reglas de cálculo del checklist financiero (sin Android, probadas en la JVM). */
object FinanceLogic {

    // ---------- 2 · Semanas ----------

    /** "dia1": 1–7, 8–14, 15–21, 22–28, 29–fin. "lunes": bloques lunes–domingo cortados por el mes. */
    fun weeks(month: YearMonth, mode: WeekMode): List<Week> {
        val first = month.atDay(1)
        val last = month.atEndOfMonth()
        val out = mutableListOf<Week>()
        var start = first
        while (!start.isAfter(last)) {
            val end = when (mode) {
                WeekMode.DIA1 -> start.plusDays(6)
                WeekMode.LUNES -> start.plusDays((DayOfWeek.SUNDAY.value - start.dayOfWeek.value).toLong())
            }.let { if (it.isAfter(last)) last else it }
            out += Week(out.size + 1, start, end)
            start = end.plusDays(1)
        }
        return out
    }

    /** montoMes × días/díasDelMes, o montoPorSemana × días/7. Redondeado a 0,1. */
    fun weekAmount(bag: WeeklyBag, week: Week, month: YearMonth): Double = Money.round1(
        bag.montoMes?.let { it * week.days / month.lengthOfMonth() }
            ?: ((bag.montoPorSemana ?: 0.0) * week.days / 7.0),
    )

    /** Total del mes: exactamente montoMes; con montoPorSemana, la suma sin redondeos intermedios. */
    fun bagTotal(bag: WeeklyBag, month: YearMonth): Double =
        bag.montoMes ?: Money.round1(weeks(month, bag.semanas).sumOf { (bag.montoPorSemana ?: 0.0) * it.days / 7.0 })

    // ---------- 1 · USD ----------

    fun toPen(amount: Double, usd: Boolean, rate: Double?): Double =
        if (usd) Money.round1(amount * (rate ?: 0.0)) else amount

    // ---------- 6 · Ingresos ----------

    fun isBusinessDay(d: LocalDate, holidays: Set<LocalDate>) =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && d !in holidays

    /** Fecha esperada (con "habil": "anterior" aplicado). */
    fun incomeDate(plan: FinancePlan, income: Income): LocalDate {
        var d = plan.mes.atDay(income.dia.coerceIn(1, plan.mes.lengthOfMonth()))
        if (income.habilAnterior) while (!isBusinessDay(d, plan.feriados)) d = d.minusDays(1)
        return d
    }

    /** Peor caso para la proyección: fecha esperada + margen (sin salir del mes). */
    fun incomeWorstDate(plan: FinancePlan, income: Income): LocalDate =
        incomeDate(plan, income).plusDays(income.margen.toLong()).let { if (it.isAfter(plan.mes.atEndOfMonth())) plan.mes.atEndOfMonth() else it }

    // ---------- Casillas ----------

    fun units(plan: FinancePlan, state: FinanceState): List<PlanUnit> {
        val m = plan.mes
        fun dayOf(d: Int) = m.atDay(d.coerceIn(1, m.lengthOfMonth()))

        val bags = plan.semanal.map { b ->
            PlanUnit(
                id = b.id, nombre = b.nombre, kind = Kind.SEMANAL, total = bagTotal(b, m), cuenta = b.cuenta, detalle = b.detalle,
                entries = weeks(m, b.semanas).map { w ->
                    Entry("w:${b.id}:${w.index}", "${b.nombre} · semana ${w.index}", weekAmount(b, w, m), w.start, week = w)
                },
            )
        }

        fun itemUnit(i: Item, kind: Kind, groupId: String? = null, keyPrefix: String = "i"): PlanUnit {
            val pen = toPen(i.monto, i.isUsd, plan.tipoCambio)
            val entries = when {
                i.dias.isNotEmpty() -> {
                    // Partes iguales, una casilla por fecha (Gimnasio 90 → 2 × 45).
                    val part = Money.round1(pen / i.dias.size)
                    i.dias.distinct().sorted().map { d ->
                        Entry("$keyPrefix:${i.id}:$d", "${i.nombre} · ${Money.day(dayOf(d))}", part, dayOf(d), i.despuesDe, i.pagadoAntes)
                    }
                }
                else -> listOf(Entry("$keyPrefix:${i.id}", i.nombre, pen, i.dia?.let(::dayOf), i.despuesDe, i.pagadoAntes))
            }
            return PlanUnit(i.id, i.nombre, kind, pen, entries, groupId, if (i.isUsd) i.monto else null, i.despuesDe, i.cuenta)
        }

        val groups = plan.grupos.flatMap { g -> g.items.filter { it.activeIn(m) }.map { itemUnit(it, Kind.GRUPO, g.id) } }
        val items = plan.items.filter { it.activeIn(m) }.map { itemUnit(it, Kind.ITEM) }
        val otros = plan.otros.filter { it.activeIn(m) }.map { itemUnit(it, Kind.OTRO) }
        val extras = state.extras.map { itemUnit(it, Kind.EXTRA, keyPrefix = "x") }
        return bags + groups + items + otros + extras
    }

    fun isChecked(e: Entry, state: FinanceState): Boolean =
        e.key in state.checks || (e.pagadoAntes && e.key !in state.unchecked)

    /** Monto efectivo de una casilla: el real si se registró, si no el planificado. */
    fun amount(e: Entry, state: FinanceState): Double = state.reals[e.key] ?: e.planned

    // ---------- 7 · Comprometido y resto ----------

    fun comprometido(units: List<PlanUnit>, state: FinanceState): Double = Money.round1(
        units.sumOf { it.total } + units.flatMap { it.entries }.sumOf { e -> state.reals[e.key]?.let { it - e.planned } ?: 0.0 },
    )

    fun resto(plan: FinancePlan, units: List<PlanUnit>, state: FinanceState): Double =
        Money.round1(presupuesto(plan, state) - comprometido(units, state))

    // ---------- Ingresos extra ----------

    fun extraPen(plan: FinancePlan, x: ExtraIncome): Double = toPen(x.monto, x.usd, plan.tipoCambio)

    /** Suma de los ingresos extra ya recibidos. */
    fun extraReceived(plan: FinancePlan, state: FinanceState): Double =
        Money.round1(state.extraIncomes.filter { it.received }.sumOf { extraPen(plan, it) })

    /** Presupuesto del mes = presupuesto de la nota + ingresos extra recibidos. */
    fun presupuesto(plan: FinancePlan, state: FinanceState): Double =
        Money.round1(plan.presupuesto + extraReceived(plan, state))

    // ---------- 8 · Disponible hoy ----------

    fun disponible(plan: FinancePlan, units: List<PlanUnit>, state: FinanceState): Double {
        val paid = units.flatMap { it.entries }
            // Lo "pagadoAntes" ya salió antes del saldo inicial: nunca se resta.
            .filter { isChecked(it, state) && !it.pagadoAntes }
            .sumOf { amount(it, state) }
        return Money.round1(plan.saldoInicial + state.incomes.values.sumOf { it.amount } + extraReceived(plan, state) - paid)
    }

    // ---------- 9 · Proyección de flujo ----------

    /**
     * Línea de tiempo desde [today] hasta fin de mes con lo pendiente y los ingresos esperados
     * (peor caso: fecha + margen). Cada día: primero los pagos, luego los ingresos y por último
     * los pagos "despuesDe" ese ingreso.
     */
    fun projection(plan: FinancePlan, state: FinanceState, today: LocalDate): Projection? {
        val first = plan.mes.atDay(1)
        val last = plan.mes.atEndOfMonth()
        if (today.isAfter(last)) return null
        val start = if (today.isBefore(first)) first else today
        val units = units(plan, state)
        var balance = disponible(plan, units, state)

        val incomeDay = plan.ingresos.associate { i ->
            i.id to (state.incomes[i.id]?.date ?: incomeWorstDate(plan, i)).let { if (it.isBefore(start)) start else it }
        }
        val pending = units.flatMap { it.entries }.filterNot { isChecked(it, state) }
        fun dayFor(e: Entry): LocalDate =
            (e.afterIncome?.let { incomeDay[it] } ?: e.date ?: first).let { if (it.isBefore(start)) start else it }

        val outBefore = pending.filter { it.afterIncome == null || it.afterIncome !in incomeDay }.groupBy(::dayFor)
        val outAfter = pending.filter { it.afterIncome != null && it.afterIncome in incomeDay }.groupBy(::dayFor)
        // Ingresos esperados: los de la nota no recibidos (peor caso) y los extra aún no recibidos (en su fecha).
        data class Arrival(val nombre: String, val amount: Double)
        val incomes = (
            plan.ingresos.filter { it.id !in state.incomes }.map { incomeDay.getValue(it.id) to Arrival(it.nombre, it.monto ?: 0.0) } +
                state.extraIncomes.filter { !it.received }.map { (if (it.date.isBefore(start)) start else it.date) to Arrival(it.nombre, extraPen(plan, it)) }
            ).groupBy({ it.first }, { it.second })

        var min = balance
        var minDate = start
        var alertStart: LocalDate? = null
        var lowest = 0.0
        var alert: FlowAlert? = null

        fun check(d: LocalDate) {
            if (balance < min - 1e-9) { min = balance; minDate = d }
            if (alert == null) {
                if (balance < -1e-9) {
                    if (alertStart == null) { alertStart = d; lowest = balance }
                    if (balance < lowest) lowest = balance
                }
            }
        }

        var d = start
        while (!d.isAfter(last)) {
            balance -= outBefore[d].orEmpty().sumOf { amount(it, state) }
            check(d)
            val arriving = incomes[d].orEmpty()
            balance += arriving.sumOf { it.amount }
            if (alertStart != null && alert == null && (arriving.isNotEmpty() || balance >= 0)) {
                val next = arriving.firstOrNull()
                alert = FlowAlert(alertStart!!, Money.round1(-lowest), next?.nombre, next?.let { d })
            }
            balance -= outAfter[d].orEmpty().sumOf { amount(it, state) }
            check(d)
            d = d.plusDays(1)
        }
        if (alertStart != null && alert == null) alert = FlowAlert(alertStart!!, Money.round1(-lowest), null, null)
        return Projection(Money.round1(min), minDate, alert)
    }

    // ---------- Ayudas para la pantalla ----------

    /** "mar 1 – dom 6 dic" */
    fun weekLabel(w: Week): String =
        "${Money.dow(w.start)} ${w.start.dayOfMonth} – ${Money.dow(w.end)} ${w.end.dayOfMonth} ${Money.month(w.end)}"

    /** Casillas de la semana actual de todas las bolsas (para el total semanal que se transfiere de una vez). */
    fun currentWeekEntries(units: List<PlanUnit>, today: LocalDate): List<Entry> =
        units.filter { it.kind == Kind.SEMANAL }.mapNotNull { currentWeek(it, today) }

    fun currentWeek(unit: PlanUnit, today: LocalDate): Entry? =
        unit.entries.firstOrNull { it.week?.contains(today) == true } ?: unit.entries.firstOrNull()

    /** Semanas en que se pagó más de lo planeado (regla: más de dos al mes → subir el semanal). */
    fun weeksOverPlan(unit: PlanUnit, state: FinanceState): Int =
        unit.entries.count { e -> (state.reals[e.key] ?: return@count false) > e.planned + 1e-9 }

    /** Próximo ingreso aún no recibido (por fecha esperada). */
    fun nextIncome(plan: FinancePlan, state: FinanceState): Income? =
        plan.ingresos.filter { it.id !in state.incomes }.minByOrNull { incomeDate(plan, it) }

    /** "~5-dic (±2)" o "24-dic". */
    fun incomeLabel(plan: FinancePlan, i: Income): String {
        val base = Money.day(incomeDate(plan, i))
        return when {
            i.margen > 0 -> "~$base (±${i.margen})"
            i.variable -> "~$base"
            else -> base
        }
    }

    /** Estado nuevo para un plan (las casillas "pagadoAntes" se derivan solas). */
    fun freshState(plan: FinancePlan, now: Long = System.currentTimeMillis()) = FinanceState(mes = plan.mes, updatedAt = now)
}
