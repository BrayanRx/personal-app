package pe.aura.wallpaper.finance

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Registro de caprichos. Datos FICTICIOS: montos, categorías y fechas inventados. */
class WhimTest {

    private val month = YearMonth.of(2030, 3)
    private var n = 0

    private fun w(monto: Double, cat: String, disfrute: Int, con: String?, rec: Boolean?, day: Int = 1 + n % 28) =
        Whim.create(monto, cat, disfrute, LocalDateTime.of(2030, 3, day, 19, 30), con, rec, "nota $n", id = "w${n++}").getOrThrow()

    private val eight = listOf(
        w(12.0, "Comida", 6, "Solo", false),
        w(25.0, "Comida", 7, "Amigos", true),
        w(30.0, "Cultura", 8, "Amigos", true),
        w(60.0, "Salida", 8, "Amigos", true),
        w(80.0, "Salida", 9, "Pareja", true),
        w(150.0, "Compras", 9, "Solo", false),
        w(200.0, "Paseo", 9, "Familia", true),
        w(300.0, "Compras", 9, "Solo", false),
    )
    // De otro mes: no cuenta en el resumen de marzo.
    private val other = Whim.create(99.0, "Otro", 2, LocalDateTime.of(2030, 2, 27, 10, 0), id = "feb").getOrThrow()

    @Test fun enjoymentPer10ByCategory() {
        val s = WhimLogic.summary(eight + other, month, WhimConfig())
        assertEquals(8, s.count)
        assertEquals(857.0, s.total, 1e-9)
        assertEquals(8.1, s.avgEnjoy!!, 1e-9)
        assertEquals(listOf("Comida", "Cultura", "Salida", "Paseo", "Compras"), s.byCategory.map { it.categoria })
        assertEquals(listOf(3.5, 2.7, 1.2, 0.5, 0.4), s.byCategory.map { it.per10 })   // 6,5 ÷ 18,5 × 10 = 3,5…
        assertEquals(62.5, s.rememberPct!!, 1e-9)
        assertEquals(8.0, s.aloneAvg!!, 1e-9)
        assertEquals(8.2, s.companyAvg!!, 1e-9)
    }

    @Test fun curveByBandAndWhereItFlattens() {
        val bands = WhimLogic.summary(eight, month, WhimConfig()).bands
        assertEquals(listOf("0–40", "40–100", "100–250", "más de 250"), bands.map { it.label })
        assertEquals(listOf(3, 2, 2, 1), bands.map { it.count })
        assertEquals(listOf(7.0, 8.5, 9.0, 9.0), bands.map { it.avgEnjoy })
        // 7 → 8,5 sube 1,5; 8,5 → 9 sube 0,5: se aplana desde 100–250 (solo se marca el primero).
        assertEquals(listOf(false, false, true, false), bands.map { it.flattens })
        assertEquals("100–250", WhimLogic.summary(eight, month, WhimConfig()).flatBand!!.label)
        // Un tramo vacío no corta la comparación: se compara con el anterior que tiene datos.
        val gap = WhimLogic.bands(listOf(eight[0], eight[7]), listOf(40.0, 100.0, 250.0))
        assertEquals(listOf(6.0, null, null, 9.0), gap.map { it.avgEnjoy })
        assertTrue(gap.none { it.flattens })
        // Tramo exacto: 40 cae en 0–40.
        assertEquals(1, WhimLogic.bands(listOf(w(40.0, "Comida", 5, null, null)), listOf(40.0))[0].count)
    }

    @Test fun lessThanEightRecordsMeansMissingData() {
        assertFalse(WhimLogic.summary(eight.take(7), month, WhimConfig()).enoughData)
        assertTrue(WhimLogic.summary(eight, month, WhimConfig()).enoughData)
        assertTrue(WhimLedger.markdown(month, eight.take(7), WhimConfig(), 0L).contains("_Faltan datos: 7 de 8 registros._"))
        val empty = WhimLogic.summary(emptyList(), month, WhimConfig())
        assertNull(empty.avgEnjoy); assertNull(empty.rememberPct); assertNull(empty.flatBand)
    }

    @Test fun configBlockAbsentPartialAndInactive() {
        assertEquals(WhimConfig(), WhimConfig.parse(null))
        assertEquals(WhimConfig(), WhimConfig.parse(JSONObject("{}")))
        val partial = WhimConfig.parse(JSONObject("""{ "tramos": [50, 20, "x", -3] }"""))
        assertTrue(partial.activo)
        assertEquals(WhimConfig.DEFAULT_CATEGORIES, partial.categorias)
        assertEquals(listOf(20.0, 50.0), partial.tramos)
        val off = WhimConfig.parse(JSONObject("""{ "activo": false, "categorias": ["Café", "", "Libros"] }"""))
        assertFalse(off.activo)
        assertEquals(listOf("Café", "Libros"), off.categorias)
        // Desde la nota del plan, y de ida y vuelta por el plan guardado.
        val plan = FinancePlan.parse("""{ "mes": "2030-03", "caprichosRegistro": { "activo": false, "tramos": [30] } }""")
        assertEquals(WhimConfig(false, WhimConfig.DEFAULT_CATEGORIES, listOf(30.0)), plan.caprichos)
        assertEquals(plan.caprichos, FinancePlan.parse(plan.toJson()).caprichos)
        assertEquals(WhimConfig(), FinancePlan.parse("""{ "mes": "2030-03" }""").caprichos)
        assertEquals(WhimConfig(), FinancePlan.parse("""{ "mes": "2030-03", "caprichosRegistro": "raro" }""").caprichos)
    }

    @Test fun roundTripThroughTheNote() {
        val md = WhimLedger.markdown(month, eight + other, WhimConfig(), 0L)
        assertTrue(md.startsWith("# Caprichos — registro 2030-03"))
        assertTrue(md.contains("Lo escribe Aura: no lo edites a mano"))
        assertTrue(md.contains("| Fecha | Monto | Categoría | Disfrute | Con quién | ¿Recordaré? | Nota |"))
        assertTrue(md.contains("| 100–250 | 2 | 9 | aquí se aplana |"))
        assertEquals(WhimLogic.ofMonth(eight, month), WhimLedger.parse(md))          // el de febrero va en su propia nota
        assertEquals(WhimLedger.fileName(month), "Caprichos — registro 2030-03.md")
        assertTrue(WhimLedger.parse("# sin bloque").isEmpty())
        // Una barra en la nota no rompe la tabla.
        val pipe = Whim.create(15.0, "Comida", 7, LocalDateTime.of(2030, 3, 2, 13, 0), nota = "menú | postre", id = "p").getOrThrow()
        assertTrue(WhimLedger.markdown(month, listOf(pipe), WhimConfig(), 0L).contains("menú \\| postre"))
        assertEquals(listOf(pipe), WhimLedger.parse(WhimLedger.markdown(month, listOf(pipe), WhimConfig(), 0L)))
    }

    @Test fun invalidAmountOrEnjoymentIsRejected() {
        val at = LocalDateTime.of(2030, 3, 5, 20, 0)
        assertTrue(Whim.create(0.0, "Comida", 5, at).isFailure)
        assertTrue(Whim.create(-8.0, "Comida", 5, at).isFailure)
        assertTrue(Whim.create(null, "Comida", 5, at).isFailure)
        assertTrue(Whim.create(10.0, "Comida", 0, at).isFailure)
        assertTrue(Whim.create(10.0, "Comida", 11, at).isFailure)
        assertTrue(Whim.create(10.0, "Comida", null, at).isFailure)
        assertEquals("El monto debe ser mayor que 0", Whim.create(0.0, "Comida", 5, at).exceptionOrNull()!!.message)
        assertTrue(Whim.create(10.0, "Comida", 10, at).isSuccess)
        // Tampoco se aceptan al leer la nota.
        assertNull(Whim.parse(JSONObject("""{ "id": "x", "fecha": "2030-03-05", "monto": 0, "disfrute": 5 }""")))
        assertNull(Whim.parse(JSONObject("""{ "id": "x", "fecha": "2030-03-05", "monto": 10, "disfrute": 12 }""")))
    }

    @Test fun leftForWhimsToday() {
        val now = LocalDateTime.of(2030, 3, 9, 21, 0)
        val balanceAt = LocalDateTime.of(2030, 3, 9, 8, 15)
        val today = listOf(
            Whim.create(9.0, "Comida", 6, LocalDateTime.of(2030, 3, 9, 7, 0), id = "antes").getOrThrow(),  // antes del saldo
            Whim.create(14.0, "Salida", 8, LocalDateTime.of(2030, 3, 9, 20, 0), id = "a").getOrThrow(),
            Whim.create(6.5, "Comida", 7, LocalDateTime.of(2030, 3, 9, 20, 40), id = "b").getOrThrow(),
            Whim.create(30.0, "Paseo", 9, LocalDateTime.of(2030, 3, 8, 20, 0), id = "ayer").getOrThrow(),
        )
        assertEquals(4.5, WhimLogic.leftToday(25.0, today, balanceAt, now), 1e-9)
        assertEquals(-5.5, WhimLogic.leftToday(15.0, today, balanceAt, now), 1e-9)
    }
}
