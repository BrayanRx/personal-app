package pe.aura.wallpaper.finance

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * Guarda el plan leído de la nota (finance_plan.json) y el estado del mes (finance_state.json).
 * El plan solo cambia al sincronizar o al "Copiar mes"; el estado, con cada casilla.
 */
class FinanceRepository(private val dir: File) {

    constructor(context: Context) : this(context.filesDir)

    private val planFile get() = File(dir, "finance_plan.json")
    private val stateFile get() = File(dir, "finance_state.json")

    fun plan(): FinancePlan? =
        if (planFile.exists()) runCatching { FinancePlan.parse(planFile.readText()) }.getOrNull() else null

    /** El plan con el modo de semanas por defecto aplicado (si la nota no lo trae). */
    fun plan(defaultWeeks: WeekMode): FinancePlan? = plan()?.withDefaultWeeks(defaultWeeks)

    /** Estado del mes del plan (uno nuevo si el guardado es de otro mes). */
    fun state(plan: FinancePlan? = plan()): FinanceState? {
        plan ?: return null
        val stored = if (stateFile.exists()) runCatching { FinanceState.parse(stateFile.readText()) }.getOrNull() else null
        return stored?.takeIf { it.mes == plan.mes } ?: FinanceLogic.freshState(plan, now = 0L)
    }

    /**
     * Sincronización desde la nota: reemplaza el plan. Si el mes cambió, empieza un estado nuevo
     * (el registro del mes anterior queda en su nota). Lanza excepción sin tocar nada si el JSON es inválido.
     * @return cantidad de líneas del plan (bolsas + ítems).
     */
    fun replacePlan(json: String): Int {
        val plan = FinancePlan.parse(json)
        val previous = if (stateFile.exists()) runCatching { FinanceState.parse(stateFile.readText()) }.getOrNull() else null
        write(planFile, plan.toJson())
        if (previous == null || previous.mes != plan.mes) saveState(FinanceLogic.freshState(plan))
        return plan.semanal.size + plan.items.size + plan.otros.size + plan.grupos.sumOf { it.items.size }
    }

    /** "Copiar diciembre": crea el plan del mes [target] a partir del actual (respeta "hasta"). */
    fun copyTo(target: YearMonth): FinancePlan? {
        val plan = plan()?.copyTo(target) ?: return null
        write(planFile, plan.toJson())
        saveState(FinanceLogic.freshState(plan))
        return plan
    }

    fun saveState(state: FinanceState, now: Long = System.currentTimeMillis()): FinanceState {
        val stamped = state.copy(updatedAt = now)
        write(stateFile, stamped.toJson().toString(2))
        return stamped
    }

    /** "Usar el de la bóveda": reemplaza el estado local tal cual (conserva su updatedAt). */
    fun replaceState(state: FinanceState) = write(stateFile, state.toJson().toString(2))

    private fun write(file: File, text: String) {
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText()); tmp.delete()
        }
    }

    companion object {
        /** El mes siguiente al plan, si ya empezó y la nota sigue en el anterior ("Sin plan para enero"). */
        fun missingMonth(plan: FinancePlan, today: LocalDate): YearMonth? {
            val current = YearMonth.from(today)
            return current.takeIf { it.isAfter(plan.mes) }
        }
    }
}

/** Operaciones sobre el estado (puras). */
object FinanceOps {
    fun toggle(state: FinanceState, e: Entry, on: Boolean, today: LocalDate): FinanceState =
        if (on) state.copy(checks = state.checks + (e.key to today), unchecked = state.unchecked - e.key)
        else state.copy(
            checks = state.checks - e.key,
            unchecked = if (e.pagadoAntes) state.unchecked + e.key else state.unchecked,
        )

    fun toggleAll(state: FinanceState, entries: List<Entry>, on: Boolean, today: LocalDate): FinanceState =
        entries.fold(state) { s, e -> toggle(s, e, on, today) }

    /** "Pagué otro monto": guarda el real y marca la casilla. */
    fun setReal(state: FinanceState, e: Entry, amount: Double, today: LocalDate): FinanceState =
        toggle(state, e, true, today).let { it.copy(reals = it.reals + (e.key to Money.round1(amount))) }

    fun clearReal(state: FinanceState, key: String): FinanceState = state.copy(reals = state.reals - key)

    fun addExtra(state: FinanceState, nombre: String, monto: Double, usd: Boolean, now: Long = System.currentTimeMillis()): FinanceState =
        state.copy(extras = state.extras + Item("extra-$now", nombre.trim(), monto, if (usd) "USD" else "PEN"))

    fun removeExtra(state: FinanceState, id: String): FinanceState {
        val keys = setOf("x:$id")
        return state.copy(
            extras = state.extras.filterNot { it.id == id },
            checks = state.checks - keys,
            reals = state.reals - keys,
        )
    }

    fun addExtraIncome(
        state: FinanceState, nombre: String, monto: Double, usd: Boolean, date: LocalDate, received: Boolean,
        now: Long = System.currentTimeMillis(),
    ): FinanceState = state.copy(
        extraIncomes = state.extraIncomes + ExtraIncome("ingreso-$now", nombre.trim(), Money.round1(monto), usd, date, received),
    )

    fun updateExtraIncome(state: FinanceState, income: ExtraIncome): FinanceState =
        state.copy(extraIncomes = state.extraIncomes.map { if (it.id == income.id) income else it })

    fun removeExtraIncome(state: FinanceState, id: String): FinanceState =
        state.copy(extraIncomes = state.extraIncomes.filterNot { it.id == id })

    fun receive(state: FinanceState, incomeId: String, amount: Double, date: LocalDate): FinanceState =
        state.copy(incomes = state.incomes + (incomeId to Received(date, Money.round1(amount))))

    fun unreceive(state: FinanceState, incomeId: String): FinanceState = state.copy(incomes = state.incomes - incomeId)
}
