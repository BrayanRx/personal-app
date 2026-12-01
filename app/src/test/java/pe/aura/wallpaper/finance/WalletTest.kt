package pe.aura.wallpaper.finance

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Caprichos de hoy, con los necesarios ficticios del encargo v0.8. */
class WalletTest {

    // Lunes a viernes: "Comida" S/ 10 a las 13:00; sábado S/ 5 a las 10:00; domingo vacío.
    private val cfg = WalletConfig.parse(
        JSONObject(
            """{ "nombre": "Billetera (necesarios + caprichos)", "semanas": "lunes",
                 "necesariosPorDia": {
                   "lun": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
                   "mar": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
                   "mie": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
                   "jue": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
                   "vie": [ { "nombre": "Comida", "monto": 10, "hora": "13:00" } ],
                   "sab": [ { "nombre": "Comida", "monto": 5, "hora": "10:00" } ],
                   "dom": [] } }""",
        ),
    )

    private val wednesday = LocalDate.of(2026, 12, 2)
    private val sunday = LocalDate.of(2026, 12, 6)
    private fun eq(expected: Double, actual: Double) = assertEquals(expected, actual, 0.051)

    @Test fun case1WednesdayMorning() {
        val now = wednesday.atTime(9, 0)
        val r = WalletLogic.compute(cfg, 100.0, now, now)
        eq(35.0, r.pending); assertEquals(5, r.days); eq(13.0, r.caprichosHoy)
        assertFalse(r.estimated); assertNull(r.shortfall)
        assertEquals(listOf(Need("Comida", 10.0, LocalTime.of(13, 0))), r.todayLeft)
    }

    @Test fun case2WednesdayAfternoon() {
        val now = wednesday.atTime(15, 0)
        val r = WalletLogic.compute(cfg, 100.0, now, now)
        eq(25.0, r.pending); assertEquals(5, r.days); eq(15.0, r.caprichosHoy)
        assertTrue(r.todayLeft.isEmpty())
    }

    @Test fun case3NotEnough() {
        val now = wednesday.atTime(9, 0)
        val r = WalletLogic.compute(cfg, 30.0, now, now)
        eq(0.0, r.caprichosHoy)
        eq(5.0, r.shortfall!!)
    }

    @Test fun case4SundayMorning() {
        val now = sunday.atTime(11, 0)
        val r = WalletLogic.compute(cfg, 20.0, now, now)
        eq(0.0, r.pending); assertEquals(1, r.days); eq(20.0, r.caprichosHoy)
    }

    @Test fun case5StaleBalanceIsEstimated() {
        val r = WalletLogic.compute(cfg, 100.0, wednesday.atTime(9, 0), wednesday.atTime(15, 0))
        assertTrue(r.estimated)
        eq(90.0, r.balance); eq(25.0, r.pending); assertEquals(5, r.days); eq(13.0, r.caprichosHoy)
    }

    @Test fun daysLeftAndWeekEnd() {
        assertEquals(7, WalletLogic.daysLeft(LocalDate.of(2026, 11, 30), WeekMode.LUNES)) // lunes
        assertEquals(1, WalletLogic.daysLeft(sunday, WeekMode.LUNES))
        // Cruza el mes: lunes 28-dic → domingo 3-ene.
        assertEquals(LocalDate.of(2027, 1, 3), WalletLogic.weekEnd(LocalDate.of(2026, 12, 28), WeekMode.LUNES))
        // "dia1": bloques 1–7 … 22–28 y 29–fin.
        assertEquals(LocalDate.of(2026, 12, 28), WalletLogic.weekEnd(LocalDate.of(2026, 12, 23), WeekMode.DIA1))
        assertEquals(LocalDate.of(2026, 12, 31), WalletLogic.weekEnd(LocalDate.of(2026, 12, 29), WeekMode.DIA1))
        assertEquals(LocalDate.of(2027, 2, 28), WalletLogic.weekEnd(LocalDate.of(2027, 2, 22), WeekMode.DIA1))
    }

    @Test fun foundByContentWithAnyKeyAndAliases() {
        val plan = FinancePlan.parse(
            """{ "mes": "2026-12", "presupuesto": 3000,
                 "otroBloque": { "x": 1 },
                 "billetera": { "nombre": "Billetera", "necesariosPorDia": {
                    "miércoles": [ { "nombre": "Pasaje", "monto": 3.5, "hora": "7:30" } ],
                    "sat": [ { "name": "Mercado", "amount": 20, "time": "10:00" } ] } } }""",
        )
        val w = plan.wallet!!
        assertEquals(listOf(Need("Pasaje", 3.5, LocalTime.of(7, 30))), w.needsOn(DayOfWeek.WEDNESDAY))
        assertEquals(20.0, w.needsOn(DayOfWeek.SATURDAY).single().monto, 0.0)
        assertEquals(WeekMode.LUNES, w.semanas)
        // Sin el bloque, la función no aparece; y el plan guardado lo conserva.
        assertNull(FinancePlan.parse("""{ "mes": "2026-12" }""").wallet)
        assertEquals(w, FinancePlan.parse(plan.toJson()).wallet)
    }
}
