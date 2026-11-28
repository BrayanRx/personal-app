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
 * Diciembre de ejemplo, reconstruido a partir de las cifras del encargo v0.6
 * (comprometido 2 496,5 · resto −46,5 · saldo mínimo 138,2 el día 8 · disponible 398 el día 6).
 * Reemplazar por la nota real "Finanzas del mes" cuando esté en el repo de pruebas.
 */
private val DICIEMBRE = """
# Finanzas del mes — JSON para la app Aura

```json
{ "version": 1, "mes": "2026-12", "moneda": "PEN", "tipoCambio": 3.42,
  "presupuesto": 2450, "saldoInicial": 1000, "feriados": ["2026-12-08", "2026-12-25"],
  "ingresos": [
    { "id": "padres", "nombre": "Padres", "dia": 8, "monto": 1200, "variable": true, "margen": 2, "cuenta": "BCP" },
    { "id": "claro", "nombre": "Claro", "dia": 25, "monto": 1250, "habil": "anterior", "cuenta": "Interbank" }
  ],
  "semanal": [
    { "id": "necesarios", "nombre": "Necesarios", "montoMes": 439, "semanas": "dia1", "cuenta": "Yape", "detalle": "Comida y transporte" },
    { "id": "caprichos", "nombre": "Caprichos", "montoMes": 650, "semanas": "dia1" }
  ],
  "grupos": [
    { "id": "fijos", "nombre": "Fijos", "items": [
      { "id": "claude", "nombre": "Claude", "monto": 20, "moneda": "USD", "dia": 5 },
      { "id": "uber", "nombre": "Uber", "monto": 56, "dias": [1, 7, 14, 21] },
      { "id": "celular", "nombre": "Celular", "monto": 39.9, "dia": 6 },
      { "id": "spotify", "nombre": "Spotify", "monto": 12.9, "dia": 15 },
      { "id": "gimnasio", "nombre": "Gimnasio", "monto": 70, "dia": 2 },
      { "id": "seguro", "nombre": "Seguro", "monto": 20, "dia": 12 },
      { "id": "corte", "nombre": "Corte", "monto": 25, "dia": 20 },
      { "id": "google", "nombre": "Google One", "monto": 8.9, "dia": 12 },
      { "id": "agua", "nombre": "Agua", "monto": 9.4, "dia": 28 },
      { "id": "luz", "nombre": "Luz", "monto": 10, "dia": 27 }
    ] },
    { "id": "kawstar", "nombre": "Kawstar", "items": [
      { "id": "servidor", "nombre": "Servidor", "monto": 163.7, "dia": 4 },
      { "id": "diseno", "nombre": "Diseño", "monto": 100, "dia": 15 },
      { "id": "publicidad", "nombre": "Publicidad", "monto": 86.3, "dia": 20 }
    ] }
  ],
  "items": [
    { "id": "ahorros", "nombre": "Ahorros", "monto": 395, "despuesDe": "claro" },
    { "id": "inversion", "nombre": "Inversión", "monto": 342, "dia": 1, "pagadoAntes": true, "cuenta": "Hapi" }
  ],
  "otros": [] }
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

    @Test fun weeklyAmounts() {
        val dec = YearMonth.of(2026, 12)
        val necesarios = plan.semanal.first()
        val weeks = FinanceLogic.weeks(dec, WeekMode.DIA1)
        assertEquals(listOf(99.1, 99.1, 99.1, 99.1, 42.5), weeks.map { FinanceLogic.weekAmount(necesarios, it, dec) })
        eq(439.0, FinanceLogic.bagTotal(necesarios, dec))
        eq(146.8, FinanceLogic.weekAmount(plan.semanal[1], weeks[0], dec))

        val feb = YearMonth.of(2027, 2)
        assertEquals(109.8, FinanceLogic.weekAmount(necesarios, FinanceLogic.weeks(feb, WeekMode.DIA1)[0], feb), 1e-9)

        val porSemana = WeeklyBag("s", "Salidas", montoMes = null, montoPorSemana = 100.0, semanas = WeekMode.LUNES)
        val lunes = FinanceLogic.weeks(dec, WeekMode.LUNES)
        assertEquals(85.7, FinanceLogic.weekAmount(porSemana, lunes.first(), dec), 1e-9)
        assertEquals(57.1, FinanceLogic.weekAmount(porSemana, lunes.last(), dec), 1e-9)
        eq(442.9, FinanceLogic.bagTotal(porSemana, dec))
        eq(400.0, FinanceLogic.bagTotal(porSemana, feb))
    }

    // ---------- USD, días repartidos, hasta ----------

    @Test fun usdToSolesAndRounding() {
        eq(68.4, FinanceLogic.toPen(20.0, true, 3.42))
        assertEquals(44.4, FinanceLogic.toPen(12.99, true, 3.42), 1e-9)
        assertEquals(2.3, Money.round1(2.25), 1e-9)
        assertEquals("2 450", Money.fmt(2450.0))
        assertEquals("68,4", Money.fmt(68.4))
        assertEquals("−46,5", Money.fmt(-46.5))
        assertEquals("S/ 1 200", Money.pen(1200.0))
        val claude = FinanceLogic.units(plan, fresh()).single { it.id == "claude" }
        assertEquals(20.0, claude.usd!!, 0.0)
        eq(68.4, claude.total)
    }

    @Test fun diasSplitIntoEqualChecks() {
        val uber = FinanceLogic.units(plan, fresh()).single { it.id == "uber" }
        assertEquals(listOf(14.0, 14.0, 14.0, 14.0), uber.entries.map { it.planned })
        assertEquals(listOf(d(1), d(7), d(14), d(21)), uber.entries.map { it.date })
    }

    @Test fun hastaExcludesFromNextMonth() {
        val item = Item("cuota", "Cuota", 100.0, hasta = YearMonth.of(2027, 2))
        assertTrue(item.activeIn(YearMonth.of(2027, 2)))
        assertFalse(item.activeIn(YearMonth.of(2027, 3)))
        val withQuota = plan.copy(items = plan.items + item)
        assertTrue(withQuota.copyTo(YearMonth.of(2027, 2)).items.any { it.id == "cuota" })
        assertFalse(withQuota.copyTo(YearMonth.of(2027, 3)).items.any { it.id == "cuota" })
    }

    // ---------- Ingresos ----------

    @Test fun businessDayBefore() {
        val claro = plan.ingresos.single { it.id == "claro" }
        assertEquals(d(24), FinanceLogic.incomeDate(plan, claro))            // 25-dic feriado (viernes) → 24
        val sat = claro.copy(dia = 26)                                          // sábado → viernes 25 feriado → 24
        assertEquals(d(24), FinanceLogic.incomeDate(plan, sat))
        val jan = plan.copy(mes = YearMonth.of(2027, 1), feriados = emptySet())
        assertEquals(LocalDate.of(2027, 1, 8), FinanceLogic.incomeDate(jan, claro.copy(dia = 10))) // domingo → viernes
        val padres = plan.ingresos.single { it.id == "padres" }
        assertEquals(d(10), FinanceLogic.incomeWorstDate(plan, padres))
        assertEquals("~8-dic (±2)", FinanceLogic.incomeLabel(plan, padres))
    }

    // ---------- Comprometido, resto, disponible ----------

    @Test fun committedAndRestWithoutMarks() {
        val s = fresh()
        val units = FinanceLogic.units(plan, s)
        eq(2496.5, FinanceLogic.comprometido(units, s))
        eq(-46.5, FinanceLogic.resto(plan, units, s))
        eq(1000.0, FinanceLogic.disponible(plan, units, s))        // inversión pagadoAntes no resta
        val inversion = units.single { it.id == "inversion" }.entries.single()
        assertTrue(FinanceLogic.isChecked(inversion, s))
    }

    @Test fun realAmountsAndPayments() {
        var s = fresh()
        val units = FinanceLogic.units(plan, s)
        val week1 = units.single { it.id == "necesarios" }.entries.first()
        s = FinanceOps.setReal(s, week1, 280.0, dec1)
        s = FinanceOps.receive(s, "padres", 1150.0, d(9))
        val u2 = FinanceLogic.units(plan, s)
        eq(2496.5 + 280 - 99.1, FinanceLogic.comprometido(u2, s))
        eq(-46.5 - 280 + 99.1, FinanceLogic.resto(plan, u2, s))
        eq(1000 + 1150 - 280.0, FinanceLogic.disponible(plan, u2, s))
        // Desmarcar y quitar el real vuelve al plan.
        s = FinanceOps.clearReal(FinanceOps.toggle(s, week1, false, dec1), week1.key)
        eq(2150.0, FinanceLogic.disponible(plan, FinanceLogic.units(plan, s), s))
        // Over-plan: dos semanas por encima.
        val bag = FinanceLogic.units(plan, s).single { it.id == "necesarios" }
        s = FinanceOps.setReal(FinanceOps.setReal(s, bag.entries[0], 120.0, dec1), bag.entries[1], 130.0, d(8))
        assertEquals(2, FinanceLogic.weeksOverPlan(bag, s))
    }

    @Test fun groupToggleMarksAll() {
        val fijos = FinanceLogic.units(plan, fresh()).filter { it.groupId == "fijos" }.flatMap { it.entries }
        val s = FinanceOps.toggleAll(fresh(), fijos, true, dec1)
        assertTrue(fijos.all { FinanceLogic.isChecked(it, s) })
        assertEquals(13, fijos.size) // 9 ítems + Uber en 4 fechas
    }

    // ---------- Proyección ----------

    @Test fun projectionWorstCaseNoAlert() {
        val p = FinanceLogic.projection(plan, fresh(), dec1)!!
        eq(138.2, p.minBalance)
        assertEquals(d(8), p.minDate)
        assertNull(p.alert)
        // Disponible del mockup el día 6 tras pagar lo de los días 1–6: 398,1.
    }

    @Test fun projectionAlertWithOpening700() {
        val p = FinanceLogic.projection(plan.copy(saldoInicial = 700.0), fresh(), dec1)!!
        val a = p.alert
        assertNotNull(a)
        assertEquals(d(8), a!!.date)
        eq(161.8, a.shortfall)
        assertEquals("Padres", a.incomeName)
        assertEquals(d(10), a.incomeDate)
        eq(-161.8, p.minBalance)
    }

    @Test fun projectionUsesMarksAndReceivedIncome() {
        // Padres llegó temprano (día 6): ya no hay hueco aunque el saldo inicial sea 700.
        val s = FinanceOps.receive(fresh(), "padres", 1200.0, d(6))
        val p = FinanceLogic.projection(plan.copy(saldoInicial = 700.0), s, d(6))!!
        assertNull(p.alert)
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

        // Mismo mes: el estado se conserva. Mes nuevo: estado nuevo.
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
        assertFalse(SyncCore.runFinance(ok, repo, "f1", force = false).changed)          // no cambió
        val broken = listOf(NoteFile("Finanzas del mes.md", "f2") { "```json\n{ roto\n```" })
        val bad = SyncCore.runFinance(broken, repo, "f1", force = false)
        assertFalse(bad.changed); assertEquals("f1", bad.sig); assertTrue(bad.error!!.startsWith("Finanzas:"))
        assertNotNull(repo.plan())
        val none = SyncCore.runFinance(emptyList(), repo, "f1", force = true)
        assertNull(none.error)                                                            // la nota es opcional
        // El registro no se confunde con la nota del plan.
        assertNull(SyncCore.findNote(listOf(NoteFile("Finanzas — registro 2026-12.md", "r") { "" }), SyncCore.FINANCE_MARKER))
    }

    @Test fun englishAliases() {
        val en = FinancePlan.parse(
            """{"month":"2026-12","budget":2450,"openingBalance":1000,"exchangeRate":3.42,
               "income":[{"name":"Parents","day":8,"amount":1200}],
               "weekly":[{"name":"Food","monthlyAmount":439,"weeks":"monday"}],
               "groups":[{"name":"Fixed","items":[{"name":"Claude","amount":20,"currency":"USD","day":5}]}],
               "extras":[{"name":"Gift","amount":50,"until":"2026-12","after":"parents"}]}""",
        )
        assertEquals(YearMonth.of(2026, 12), en.mes)
        eq(2450.0, en.presupuesto)
        assertEquals(1200.0, en.ingresos.single().monto!!, 0.0)
        assertEquals(WeekMode.LUNES, en.semanal.single().semanas)
        assertTrue(en.grupos.single().items.single().isUsd)
        assertEquals("parents", en.otros.single().despuesDe)
        assertEquals(YearMonth.of(2026, 12), en.otros.single().hasta)
    }

    @Test fun ledgerRoundTripAndReminders() {
        var s = FinanceOps.addExtra(fresh(), "Regalo", 50.0, usd = false, now = 1L)
        s = FinanceOps.receive(s, "padres", 1180.0, d(9)).copy(updatedAt = 123L)
        val md = FinanceLedger.markdown(plan, s)
        assertTrue(md.contains("| Concepto | Planificado | Real | Pagado el | Cuenta |"))
        assertTrue(md.contains("Regalo (añadido)"))
        assertEquals(s, FinanceLedger.parseState(md))
        assertEquals("Finanzas — registro 2026-12.md", FinanceLedger.fileName(plan))

        assertEquals(listOf("Hoy vencen 3 pagos: S/ 259,9"), FinanceAlarms.messages(plan, fresh(), dec1))
        assertEquals(listOf("Hoy: Servidor S/ 163,7"), FinanceAlarms.messages(plan, fresh(), d(4)))
        assertTrue(FinanceAlarms.messages(plan, fresh(), d(24)).any { it.startsWith("Hoy debería llegar: Claro") })
    }
}
