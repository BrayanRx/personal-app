package pe.aura.wallpaper.finance

import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Nota "Finanzas — registro AAAA-MM.md" que Aura escribe en la bóveda para que Claude vea lo real:
 * una tabla legible + un bloque json con el estado completo. Nunca toca la nota del plan.
 */
object FinanceLedger {

    fun fileName(plan: FinancePlan) = "Finanzas — registro ${plan.mes}.md"

    /** "28-nov 18:47" */
    fun stamp(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        return Money.day(t.toLocalDate()) + " " + DateTimeFormatter.ofPattern("HH:mm").format(t)
    }

    fun markdown(plan: FinancePlan, state: FinanceState, writtenAt: Long = System.currentTimeMillis()): String {
        val units = FinanceLogic.units(plan, state)
        val sb = StringBuilder()
        sb.appendLine("# Finanzas — registro ${plan.mes}")
        sb.appendLine()
        sb.appendLine("_Último cambio: ${stamp(state.updatedAt)} · escrito: ${stamp(writtenAt)}. Lo escribe Aura: no lo edites a mano; el plan vive en «Finanzas del mes»._")
        sb.appendLine()
        sb.appendLine("| Presupuesto | Comprometido | Resto | Disponible |")
        sb.appendLine("|---:|---:|---:|---:|")
        sb.appendLine(
            "| ${Money.fmt(FinanceLogic.presupuesto(plan, state))} | ${Money.fmt(FinanceLogic.comprometido(units, state))} | " +
                "${Money.fmt(FinanceLogic.resto(plan, units, state))} | ${Money.fmt(FinanceLogic.disponible(plan, units, state))} |",
        )
        sb.appendLine()
        sb.appendLine("## Pagos")
        sb.appendLine()
        sb.appendLine("| Concepto | Planificado | Real | Pagado el | Cuenta |")
        sb.appendLine("|---|---:|---:|---|---|")
        units.forEach { u ->
            u.entries.forEach { e ->
                val paid = when {
                    e.key in state.checks -> state.checks.getValue(e.key).toString()
                    FinanceLogic.isChecked(e, state) -> "antes del mes"
                    else -> ""
                }
                val real = state.reals[e.key]?.let { Money.fmt(it) } ?: ""
                val label = if (u.kind == Kind.EXTRA) "${e.label} (añadido)" else e.label
                sb.appendLine("| ${cell(label)} | ${Money.fmt(e.planned)} | $real | $paid | ${cell(u.cuenta ?: "")} |")
            }
        }
        sb.appendLine()
        sb.appendLine("## Ingresos")
        sb.appendLine()
        sb.appendLine("| Ingreso | Esperado | Recibido el | Monto |")
        sb.appendLine("|---|---|---|---:|")
        plan.ingresos.forEach { i ->
            val r = state.incomes[i.id]
            val expected = (if (i.monto == null) "?" else Money.fmt(i.monto)) + " · " + FinanceLogic.incomeLabel(plan, i)
            sb.appendLine("| ${cell(i.nombre)} | $expected | ${r?.date ?: ""} | ${r?.let { Money.fmt(it.amount) } ?: ""} |")
        }
        if (state.extraIncomes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## Ingresos extra")
            sb.appendLine()
            sb.appendLine("| Ingreso | Fecha | Monto | Recibido |")
            sb.appendLine("|---|---|---:|---|")
            state.extraIncomes.forEach { x ->
                val amount = (if (x.usd) "${Money.usd(x.monto)} ~ " else "") + Money.pen(FinanceLogic.extraPen(plan, x))
                sb.appendLine("| ${cell(x.nombre)} | ${x.date} | $amount | ${if (x.received) "sí" else "pendiente"} |")
            }
        }
        sb.appendLine()
        sb.appendLine("## Estado (para Aura)")
        sb.appendLine()
        sb.appendLine("```json")
        sb.appendLine(state.toJson().toString(2))
        sb.appendLine("```")
        return sb.toString()
    }

    /** Lee el estado del bloque json de un registro (null si no se puede). */
    fun parseState(markdown: String): FinanceState? =
        runCatching { FinanceState.parse(JSONObject(NoteJson.extract(markdown).trim()).toString()) }.getOrNull()

    private fun cell(s: String) = s.replace("|", "\\|")
}
