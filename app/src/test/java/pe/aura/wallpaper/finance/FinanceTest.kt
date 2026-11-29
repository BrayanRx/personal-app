package pe.aura.wallpaper.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pe.aura.wallpaper.sync.NoteFile
import pe.aura.wallpaper.sync.SyncCore
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * Plan FICTICIO de diciembre 2026 (no contiene datos de nadie). Cifras de referencia:
 * comprometido 1 785 · resto 1 215 · saldo mínimo 371,7 el día 7 (peor caso de "Familia").
 */
private val DICIEMBRE = """
# Finanzas del mes — ejemplo ficticio

```json
{ "version": 1, "mes": "2026-12", "moneda": "PEN", "tipoCambio": 3.5,
  "presupuesto": 3000, "saldoInicial": 850, "feriados": ["2026-12-08", "2026-12-25"],
  "ingresos": [
    { "id": "familia", "nombre": "Familia", "dia": 5, "monto": 900, "variable": true, "margen": 2, "cuenta": "Banco B" },
    { "id": "trabajo", "nombre": "Trabajo", "dia": 15, "monto": 2000, "habil": "anterior", "cuenta": "Banco A" }
  ],
  "semanal": [
    { "id": "comida", "nombre": "Comida", "montoMes": 600, "semanas": "lunes", "cuenta": "Banco A", "detalle": "Mercado y pasajes" },
    { "id": "ocio", "nombre": "Ocio", "montoMes": 350, "semanas": "lunes" }
  ],
  "grupos": [
    { "id": "fijos", "nombre": "Fijos", "items": [
      { "id": "streaming", "nombre": "Streaming", "monto": 10, "moneda": "USD", "dia": 3 },
      { "id": "celular", "nombre": "Celular", "monto": 40, "dia": 10 },
      { "id": "gimnasio", "nombre": "Gimnasio", "monto": 90, "dias": [1, 15] }
    ] }
  ],
  "items": [
    { "id": "ahorro", "nombre": "Ahorro", "monto": 300, "despuesDe": "trabajo" },
    { "id": "inversion", "nombre": "Inversión", "monto": 250, "dia": 1, "pagadoAntes": true, "cuenta": "Banco B" }
  ],
  "otros": [ { "id": "curso", "nombre": "Curso", "monto": 120, "dia": 20, "hasta": "2027-02" } ] }
```
""".trimIndent()

class FinanceTest {

    @get:Rule val tmp = TemporaryFolder()

    private val plan = FinancePlan.parse(DICIEMBRE)
    private val dec1 = LocalDate.of(2026, 12, 1)
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private fun fresh() = FinanceLogic.freshState(plan, 0)
    private fun eq(expected: Double, actual: Double) = assertEquals(expected, actual, 0.051)

    // ---------- Semanas ----------

    @Test fun weeksDia1AndLunes() {
        val dec = YearMonth.of(2026, 12)
        assertEquals(listOf(7, 7, 7, 7, 3), FinanceLogic.weeks(dec, WeekMode.DIA1).map { it.days })
        val lunes = FinanceLogic.weeks(dec, WeekMode.LUNES)
        assertEquals(listOf(6, 7, 7, 7, 4), lunes.map { it.days })     // 1-dic es martes
        assertEquals(d(7), lunes[1].start)
        val feb = YearMonth.of(2027, 2)                                   // 28 días, empieza lunes
        assertEquals(listOf(7, 7, 7, 7), FinanceLogic.weeks(feb, WeekMode.DIA1).map { it.days })
        assertEquals(listOf(7, 7, 7, 7), FinanceLogic.weeks(feb, WeekMode.LUNES).map { it.days })
    }

    @Test fun weeklyAmountsLunesAndDia1() {
        val dec = YearMonth.of(2026, 12)
        val comida = plan.semanal.first()
        val lunes = FinanceLogic.weeks(dec, WeekMode.LUNES)
        assertEquals(listOf(116.1, 135.5, 135.5, 135.5, 77.4), lunes.map { FinanceLogic.weekAmount(comida, it, dec) })
        eq(600.0, FinanceLogic.bagTotal(comida, dec))
        val dia1 = FinanceLogic.weeks(dec, WeekMode.DIA1)
        assertEquals(listOf(135.5, 135.5, 135.5, 135.5, 58.1), dia1.map { FinanceLogic.weekAmount(comida.copy(semanas = WeekMode.DIA1), it, dec) })

        val feb = YearMonth.of(2027, 2)
        assertEquals(150.0, FinanceLogic.weekAmount(comida, FinanceLogic.weeks(feb, WeekMode.DIA1)[0], feb), 1e-9)

        val porSemana = WeeklyBag("s", "Salidas", montoMes = null, montoPorSemana = 120.0, semanas = WeekMode.LUNES)
        assertEquals(102.9, FinanceLogic.weekAmount(porSemana, lunes.first(), dec), 1e-9)
        assertEquals(68.6, FinanceLogic.weekAmount(porSemana, lunes.last(), dec), 1e-9)
        eq(531.4, FinanceLogic.bagTotal(porSemana, dec))
        eq(480.0, FinanceLogic.bagTotal(porSemana, feb))
    }

    @Test fun weekLabelsAndWeeklyTotal() {
        val lunes = FinanceLogic.weeks(YearMonth.of(2026, 12), WeekMode.LUNES)
        assertEquals("mar 1 – dom 6 dic", FinanceLogic.weekLabel(lunes.first()))
        assertEquals("lun 28 – jue 31 dic", FinanceLogic.weekLabel(lunes.last()))
        // Lunes 7 – domingo 13: Comida 135,5 + Ocio 79,0 = 214,5, marcables de una vez.
        val units = FinanceLogic.units(plan, fresh())
        val week = FinanceLogic.currentWeekEntries(units, d(9))
        eq(214.5, week.sumOf { it.planned })
        val s = FinanceOps.toggleAll(fresh(), week, true, d(9))
        assertTrue(week.all { FinanceLogic.isChecked(it, s) })
    }

    @Test fun defaultWeekModeOnlyWhenNoteOmitsIt() {
        val sinModo = FinancePlan.parse(DICIEMBRE.replace(", \"semanas\": \"lunes\"", ""))
        assertFalse(sinModo.semanal.first().semanasExplicit)
        assertEquals(WeekMode.LUNES, sinModo.withDefaultWeeks(WeekMode.LUNES).semanal.first().semanas)
        assertTrue(plan.semanal.first().semanasExplicit)
        assertEquals(WeekMode.LUNES, plan.withDefaultWeeks(WeekMode.DIA1).semanal.first().semanas) // manda la nota
    }

    // ---------- USD, días repartidos, hasta ----------

    @Test fun usdToSolesAndRounding() {
        eq(35.0, FinanceLogic.toPen(10.0, true, 3.5))
        assertEquals(45.5, FinanceLogic.toPen(12.99, true, 3.5), 1e-9)
        assertEquals(2.3, Money.round1(2.25), 1e-9)
        assertEquals("3 000", Money.fmt(3000.0))
        assertEquals("35,5", Money.fmt(35.5))
        assertEquals("−12,5", Money.fmt(-12.5))
        assertEquals("S/ 1 215", Money.pen(1215.0))
        val streaming = FinanceLogic.units(plan, fresh()).single { it.id == "streaming" }
        assertEquals(10.0, streaming.usd!!, 0.0)
        eq(35.0, streaming.total)
    }

    @Test fun diasSplitIntoEqualChecks() {
        val gym = FinanceLogic.units(plan, fresh()).single { it.id == "gimnasio" }
        assertEquals(listOf(45.0, 45.0), gym.entries.map { it.planned })
        assertEquals(listOf(d(1), d(15)), gym.entries.map { it.date })
    }

    @Test fun hastaExcludesFromNextMonth() {
        val curso = plan.otros.single()
        assertTrue(curso.activeIn(YearMonth.of(2027, 2)))
        assertFalse(curso.activeIn(YearMonth.of(2027, 3)))
        assertTrue(plan.copyTo(YearMonth.of(2027, 2)).otros.any { it.id == "curso" })
        assertFalse(plan.copyTo(YearMonth.of(2027, 3)).otros.any { it.id == "curso" })
    }

    // ---------- Ingresos ----------

    @Test fun businessDayBefore() {
        val trabajo = plan.ingresos.single { it.id == "trabajo" }
        assertEquals(d(15), FinanceLogic.incomeDate(plan, trabajo))                         // martes hábil
        assertEquals(d(24), FinanceLogic.incomeDate(plan, trabajo.copy(dia = 25)))          // 25 feriado (viernes) → 24
        assertEquals(d(24), FinanceLogic.incomeDate(plan, trabajo.copy(dia = 26)))          // sábado → 25 feriado → 24
        val jan = plan.copy(mes = YearMonth.of(2027, 1), feriados = emptySet())
        assertEquals(LocalDate.of(2027, 1, 8), FinanceLogic.incomeDate(jan, trabajo.copy(dia = 10))) // domingo → viernes
        val familia = plan.ingresos.single { it.id == "familia" }
        assertEquals(d(7), FinanceLogic.incomeWorstDate(plan, familia))
        assertEquals("~5-dic (±2)", FinanceLogic.incomeLabel(plan, familia))
    }

    // ---------- Comprometido, resto, disponible ----------

    @Test fun committedAndRestWithoutMarks() {
        val s = fresh()
        val units = FinanceLogic.units(plan, s)
        eq(1785.0, FinanceLogic.comprometido(units, s))
        eq(1215.0, FinanceLogic.resto(plan, units, s))
        eq(850.0, FinanceLogic.disponible(plan, units, s))           // inversión pagadoAntes no resta
        val inversion = units.single { it.id == "inversion" }.entries.single()
        assertTrue(FinanceLogic.isChecked(inversion, s))
    }

    @Test fun realAmountsAndPayments() {
        var s = fresh()
        val units = FinanceLogic.units(plan, s)
        val week1 = units.single { it.id == "comida" }.entries.first()
        s = FinanceOps.setReal(s, week1, 150.0, dec1)
        s = FinanceOps.receive(s, "familia", 950.0, d(6))
        val u2 = FinanceLogic.units(plan, s)
        eq(1785 + 150 - 116.1, FinanceLogic.comprometido(u2, s))
        eq(1215 - 150 + 116.1, FinanceLogic.resto(plan, u2, s))
        eq(850 + 950 - 150.0, FinanceLogic.disponible(plan, u2, s))
        s = FinanceOps.clearReal(FinanceOps.toggle(s, week1, false, dec1), week1.key)
        eq(1800.0, FinanceLogic.disponible(plan, FinanceLogic.units(plan, s), s))
        val bag = FinanceLogic.units(plan, s).single { it.id == "comida" }
        s = FinanceOps.setReal(FinanceOps.setReal(s, bag.entries[0], 130.0, dec1), bag.entries[1], 140.0, d(8))
        assertEquals(2, FinanceLogic.weeksOverPlan(bag, s))
    }

    @Test fun groupToggleMarksAll() {
        val fijos = FinanceLogic.units(plan, fresh()).filter { it.groupId == "fijos" }.flatMap { it.entries }
        val s = FinanceOps.toggleAll(fresh(), fijos, true, dec1)
        assertTrue(fijos.all { FinanceLogic.isChecked(it, s) })
        assertEquals(4, fijos.size) // Streaming, Celular y Gimnasio en 2 fechas
    }

    // ---------- Ingresos extra ----------

    @Test fun receivedExtraIncomeRaisesAvailableAndRest() {
        val s = FinanceOps.addExtraIncome(fresh(), "Venta", 200.0, usd = false, date = d(2), received = true, now = 1L)
        val units = FinanceLogic.units(plan, s)
        eq(1050.0, FinanceLogic.disponible(plan, units, s))
        eq(3200.0, FinanceLogic.presupuesto(plan, s))
        eq(1415.0, FinanceLogic.resto(plan, units, s))
        // En dólares se convierte con tipoCambio.
        val usd = FinanceOps.addExtraIncome(fresh(), "Freelance", 20.0, usd = true, date = d(2), received = true, now = 2L)
        eq(70.0, FinanceLogic.extraReceived(plan, usd))
    }

    @Test fun pendingExtraIncomeOnlyEntersProjection() {
        val low = plan.copy(saldoInicial = 250.0)
        val s = FinanceOps.addExtraIncome(fresh(), "Venta", 200.0, usd = false, date = d(2), received = false, now = 1L)
        val units = FinanceLogic.units(low, s)
        eq(250.0, FinanceLogic.disponible(low, units, s))
        eq(1215.0, FinanceLogic.resto(low, units, s))
        // Sin el extra el hueco es de 228,3 desde el día 3; con el extra del día 2 baja a 28,3 el día 7.
        val alert = FinanceLogic.projection(low, s, dec1)!!.alert!!
        assertEquals(d(7), alert.date)
        eq(28.3, alert.shortfall)
        // Editar y borrar.
        val x = s.extraIncomes.single()
        val edited = FinanceOps.updateExtraIncome(s, x.copy(received = true))
        assertTrue(edited.extraIncomes.single().received)
        assertTrue(FinanceOps.removeExtraIncome(edited, x.id).extraIncomes.isEmpty())
    }

    // ---------- Proyección ----------

    @Test fun projectionWorstCaseNoAlert() {
        val p = FinanceLogic.projection(plan, fresh(), dec1)!!
        eq(371.7, p.minBalance)
        assertEquals(d(7), p.minDate)
        assertNull(p.alert)
    }

    @Test fun projectionAlertWithLowOpeningBalance() {
        val p = FinanceLogic.projection(plan.copy(saldoInicial = 250.0), fresh(), dec1)!!
        val a = p.alert
        assertNotNull(a)
        assertEquals(d(3), a!!.date)                 // baja de 0 el día 3
        eq(228.3, a.shortfall)                       // el punto más bajo, el día 7, antes de que llegue Familia
        assertEquals("Familia", a.incomeName)
        assertEquals(d(7), a.incomeDate)
        eq(-228.3, p.minBalance)
    }

    @Test fun projectionUsesReceivedIncome() {
        val s = FinanceOps.receive(fresh(), "familia", 900.0, d(3))
        assertNull(FinanceLogic.projection(plan.copy(saldoInicial = 250.0), s, d(3))!!.alert)
    }

    // ---------- Persistencia, sincronización y registro ----------

    @Test fun invalidJsonKeepsPlanAndState() {
        val repo = FinanceRepository(tmp.root)
        repo.replacePlan(DICIEMBRE)
        val entry = FinanceLogic.units(plan, repo.state()!!).first().entries.first()
        repo.saveState(FinanceOps.toggle(repo.state()!!, entry, true, dec1))
        val planBefore = File(tmp.root, "finance_plan.json").readText()
        val stateBefore = File(tmp.root, "finance_state.json").readText()

        assertTrue(runCatching { repo.replacePlan("```json\n{\"mes\": \"2026-12\", \"items\": [\n```") }.isFailure)
        assertTrue(runCatching { repo.replacePlan("{\"presupuesto\": 10}") }.isFailure) // falta "mes"
        assertEquals(planBefore, File(tmp.root, "finance_plan.json").readText())
        assertEquals(stateBefore, File(tmp.root, "finance_state.json").readText())

        repo.replacePlan(DICIEMBRE)
        assertTrue(entry.key in repo.state()!!.checks)
        repo.replacePlan(DICIEMBRE.replace("\"2026-12\"", "\"2027-01\""))
        assertTrue(repo.state()!!.checks.isEmpty())
    }

    @Test fun syncFinanceNoteRules() {
        val repo = FinanceRepository(tmp.root)
        val ok = listOf(NoteFile("Finanzas del mes — JSON para la app Aura.md", "f1") { DICIEMBRE })
        val first = SyncCore.runFinance(ok, repo, null, force = false)
        assertTrue(first.changed); assertEquals("f1", first.sig); assertNull(first.error)
        assertFalse(SyncCore.runFinance(ok, repo, "f1", force = false).changed)
        val broken = listOf(NoteFile("Finanzas del mes.md", "f2") { "```json\n{ roto\n```" })
        val bad = SyncCore.runFinance(broken, repo, "f1", force = false)
        assertFalse(bad.changed); assertEquals("f1", bad.sig); assertTrue(bad.error!!.startsWith("Finanzas:"))
        assertNotNull(repo.plan())
        assertNull(SyncCore.runFinance(emptyList(), repo, "f1", force = true).error)
        assertNull(SyncCore.findNote(listOf(NoteFile("Finanzas — registro 2026-12.md", "r") { "" }), SyncCore.FINANCE_MARKER))
    }

    @Test fun englishAliases() {
        val en = FinancePlan.parse(
            """{"month":"2026-12","budget":3000,"openingBalance":850,"exchangeRate":3.5,
               "income":[{"name":"Job","day":15,"amount":2000}],
               "weekly":[{"name":"Food","monthlyAmount":600,"weeks":"monday"}],
               "groups":[{"name":"Fixed","items":[{"name":"Streaming","amount":10,"currency":"USD","day":3}]}],
               "extras":[{"name":"Gift","amount":50,"until":"2026-12","after":"job"}]}""",
        )
        assertEquals(YearMonth.of(2026, 12), en.mes)
        eq(3000.0, en.presupuesto)
        assertEquals(2000.0, en.ingresos.single().monto!!, 0.0)
        assertEquals(WeekMode.LUNES, en.semanal.single().semanas)
        assertTrue(en.grupos.single().items.single().isUsd)
        assertEquals("job", en.otros.single().despuesDe)
        assertEquals(YearMonth.of(2026, 12), en.otros.single().hasta)
    }

    @Test fun ledgerRoundTripAndReminders() {
        var s = FinanceOps.addExtra(fresh(), "Regalo", 50.0, usd = false, now = 1L)
        s = FinanceOps.addExtraIncome(s, "Venta", 200.0, usd = false, date = d(2), received = true, now = 2L)
        s = FinanceOps.receive(s, "familia", 880.0, d(6)).copy(updatedAt = 123L)
        val md = FinanceLedger.markdown(plan, s, writtenAt = 456L)
        assertTrue(md.contains("| Concepto | Planificado | Real | Pagado el | Cuenta |"))
        assertTrue(md.contains("Regalo (añadido)"))
        assertTrue(md.contains("## Ingresos extra"))
        assertTrue(md.contains("Último cambio: ${FinanceLedger.stamp(123L)} · escrito: ${FinanceLedger.stamp(456L)}"))
        assertEquals(s, FinanceLedger.parseState(md))
        assertEquals("Finanzas — registro 2026-12.md", FinanceLedger.fileName(plan))

        assertEquals(listOf("Hoy vencen 3 pagos: S/ 228,8"), FinanceAlarms.messages(plan, fresh(), dec1))
        assertEquals(listOf("Hoy: Streaming S/ 35"), FinanceAlarms.messages(plan, fresh(), d(3)))
        assertTrue(FinanceAlarms.messages(plan, fresh(), d(15)).any { it.startsWith("Hoy debería llegar: Trabajo") })
    }
}
