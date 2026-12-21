package pe.aura.wallpaper.priorities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Datos ficticios: proyectos, metas y fechas inventados. */
class PrioritiesTest {

    private val today = LocalDate.of(2031, 3, 10)

    private val full = """
        # Prioridades — JSON

        ```json
        {
          "version": 1,
          "actualizado": "2031-03-08",
          "prioridades": [
            { "id": "huerto", "titulo": "Entrevistas a jardineros", "proyecto": "Huerto Vertical",
              "inicio": "2031-03-01", "fecha": "2031-03-31", "meta": 15, "unidad": "entrevistas",
              "avance": 4, "siguiente": "Llamar a Ana", "principal": true },
            { "id": "libro", "titulo": "Borrador del cuento", "fecha": "2031-04-05" }
          ]
        }
        ```
    """.trimIndent()

    private fun p(id: String, fecha: String, inicio: String? = null, meta: Double? = null, avance: Double = 0.0, principal: Boolean = false, unidad: String? = null) =
        Priority(id, "Título $id", LocalDate.parse(fecha), inicio = inicio?.let(LocalDate::parse), meta = meta, avance = avance, principal = principal, unidad = unidad)

    private fun mv(id: String, prio: String, at: String, kind: MoveKind = MoveKind.SUMA, nota: String? = null) =
        Move(id, prio, LocalDateTime.parse(at), kind, nota)

    // ---------- Parseo ----------

    @Test fun parsesCompleteNote() {
        val d = PrioritiesData.parse(full, today)
        assertEquals(LocalDate.of(2031, 3, 8), d.actualizado)
        assertEquals(2, d.prioridades.size)
        val h = d.prioridades[0]
        assertEquals("huerto", h.id)
        assertEquals("Huerto Vertical", h.proyecto)
        assertEquals(LocalDate.of(2031, 3, 1), h.inicio)
        assertEquals(15.0, h.meta!!, 0.0)
        assertEquals("entrevistas", h.unidad)
        assertEquals(4.0, h.avance, 0.0)
        assertEquals("Llamar a Ana", h.siguiente)
        assertTrue(h.principal)
        assertEquals(0, d.omitidas)
        assertEquals(0, d.invalidas)
    }

    @Test fun parsesPartialItemsAndSkipsInvalidOnes() {
        val d = PrioritiesData.parse(
            """{"prioridades":[{"id":"a","titulo":"Solo lo mínimo","fecha":"2031-05-01"},
               {"id":"b","fecha":"2031-05-02"},{"titulo":"sin id","fecha":"2031-05-03"},
               {"id":"c","titulo":"fecha rota","fecha":"mañana"}]}""",
            today,
        )
        assertNull(d.actualizado)
        assertEquals(listOf("a"), d.prioridades.map { it.id })
        val a = d.prioridades[0]
        assertNull(a.meta); assertNull(a.inicio); assertNull(a.proyecto); assertNull(a.siguiente)
        assertEquals(0.0, a.avance, 0.0)
        assertFalse(a.principal)
        assertEquals(3, d.invalidas)
    }

    @Test fun moreThanFiveKeepsNearestDates() {
        val dates = listOf("2031-03-01", "2031-03-12", "2031-03-20", "2031-04-30", "2031-06-01", "2031-03-15", "2031-08-01")
        val items = dates.mapIndexed { i, f -> """{"id":"p$i","titulo":"Meta $i","fecha":"$f"}""" }.joinToString(",")
        val d = PrioritiesData.parse("""{"actualizado":"2031-03-09","prioridades":[$items]}""", today)
        assertEquals(5, d.prioridades.size)
        assertEquals(2, d.omitidas)
        // Se prefieren las que vienen; sale la más lejana y la vencida. Orden por fecha.
        assertEquals(listOf("p1", "p5", "p2", "p3", "p4"), d.prioridades.map { it.id })
    }

    @Test(expected = Exception::class) fun invalidJsonThrows() {
        PrioritiesData.parse("```json\n{ \"prioridades\": [ \n```", today)
    }

    // ---------- Estado en cada borde ----------

    @Test fun statusBoundaries() {
        // Plazo de 10 días; al día 5 la fracción es 0.5.
        val base = p("x", "2031-03-15", inicio = "2031-03-05", meta = 10.0)
        assertEquals(Status.CUMPLIDA, PrioritiesLogic.status(base, 10.0, today))
        assertEquals(Status.CUMPLIDA, PrioritiesLogic.status(base, 12.0, LocalDate.of(2031, 4, 1)))
        assertEquals(Status.A_TIEMPO, PrioritiesLogic.status(base, 5.0, today)) // 0.5 ≥ 0.5
        assertEquals(Status.EN_RIESGO, PrioritiesLogic.status(base, 4.0, today)) // 0.4 < 0.5
        assertEquals(Status.EN_RIESGO, PrioritiesLogic.status(base, 9.9, LocalDate.of(2031, 3, 15))) // el día de la fecha aún no vence
        assertEquals(Status.VENCIDA, PrioritiesLogic.status(base, 9.9, LocalDate.of(2031, 3, 16)))
        // Sin inicio: a tiempo hasta la fecha. Sin meta: sin meta hasta que vence.
        assertEquals(Status.A_TIEMPO, PrioritiesLogic.status(p("y", "2031-03-15", meta = 10.0), 0.0, today))
        assertEquals(Status.SIN_META, PrioritiesLogic.status(p("z", "2031-03-15"), 3.0, today))
        assertEquals(Status.VENCIDA, PrioritiesLogic.status(p("z", "2031-03-15"), 3.0, LocalDate.of(2031, 3, 20)))
    }

    // ---------- Avance combinado ----------

    @Test fun combinesJsonAndLedgerWithoutDoubleCounting() {
        val pr = p("h", "2031-03-31", meta = 15.0, avance = 4.0)
        val actualizado = LocalDate.of(2031, 3, 8)
        val moves = listOf(
            mv("m1", "h", "2031-03-07T10:00"), // antes: ya incluido en el JSON
            mv("m2", "h", "2031-03-08T23:59"), // el mismo día: ya incluido
            mv("m3", "h", "2031-03-09T00:00"), // después: cuenta
            mv("m4", "h", "2031-03-10T09:00"), // cuenta
            mv("m5", "h", "2031-03-10T09:30", MoveKind.RESTA), // resta
            mv("m6", "otra", "2031-03-10T09:00"), // otra prioridad
            mv("m7", "h", "2031-03-10T10:00", MoveKind.HECHA, "Llamar a Ana"), // no mueve el avance
        )
        assertEquals(5.0, PrioritiesLogic.avance(pr, moves, actualizado), 0.0)
        // Cuando Claude actualiza el JSON a 6 con fecha 10, nada se cuenta dos veces.
        assertEquals(6.0, PrioritiesLogic.avance(pr.copy(avance = 6.0), moves, LocalDate.of(2031, 3, 10)), 0.0)
        // Nunca baja de cero.
        assertEquals(0.0, PrioritiesLogic.avance(pr.copy(avance = 0.0), listOf(mv("r", "h", "2031-03-09T08:00", MoveKind.RESTA)), actualizado), 0.0)
    }

    @Test fun nextActionDoneMatchesByText() {
        val pr = p("h", "2031-03-31").copy(siguiente = "Llamar a Ana")
        val done = listOf(mv("d", "h", "2031-03-08T10:00", MoveKind.HECHA, "Llamar a Ana"))
        assertTrue(PrioritiesLogic.view(pr, done, LocalDate.of(2031, 3, 8), today).nextDone)
        assertFalse(PrioritiesLogic.view(pr.copy(siguiente = "Enviar resumen"), done, null, today).nextDone)
    }

    // ---------- Registro: ida y vuelta ----------

    @Test fun ledgerRoundTrip() {
        val data = PrioritiesData.parse(full, today)
        val moves = listOf(
            mv("a1", "huerto", "2031-03-09T18:05", nota = "Ana, Vivero Sur"),
            mv("a2", "huerto", "2031-03-10T08:00", MoveKind.RESTA),
            mv("a3", "huerto", "2031-03-10T08:10", MoveKind.HECHA, "Llamar a Ana"),
            mv("a4", "libro", "2031-03-10T09:00", nota = "nota con | barra"),
        )
        val md = PrioritiesLedger.markdown(data, moves, today, LocalDateTime.of(2031, 3, 10, 9, 30))
        assertTrue(md.contains("Lo escribe Aura: no lo edites a mano"))
        assertTrue(md.contains("| huerto | Entrevistas a jardineros | 4 | 15 | En riesgo | 2031-03-31 |"))
        assertTrue(md.contains("| 2031-03-09 18:05 | huerto | +1 | Ana, Vivero Sur |  |"))
        assertTrue(md.contains("| 2031-03-10 08:00 | huerto | −1 |  |  |"))
        assertEquals(moves.sortedBy { it.at }, PrioritiesLedger.parse(md))
        assertEquals(emptyList<Move>(), PrioritiesLedger.parse("nota sin datos"))
    }

    // ---------- Fondo ----------

    @Test fun wallpaperLineWithPrincipal() {
        val views = PrioritiesLogic.views(PrioritiesData.parse(full, today), emptyList(), today)
        assertEquals("31-mar · entrevistas 4/15 · faltan 21 días", PrioritiesLogic.wallpaperLine(views))
    }

    @Test fun wallpaperLineWithoutPrincipalUsesNearestNotMet() {
        val data = PrioritiesData(
            LocalDate.of(2031, 3, 1),
            listOf(
                p("lejos", "2031-04-30", meta = 3.0, unidad = "talleres"),
                p("hecho", "2031-03-11", meta = 2.0, avance = 2.0),
                p("cerca", "2031-03-11", meta = 8.0, avance = 1.0, unidad = "visitas"),
            ),
        )
        val views = PrioritiesLogic.views(data, emptyList(), today)
        assertEquals("11-mar · visitas 1/8 · falta 1 día", PrioritiesLogic.wallpaperLine(views))
        assertNull(PrioritiesLogic.wallpaperLine(emptyList()))
    }

    @Test fun daysTexts() {
        assertEquals("vence hoy", PrioritiesLogic.daysText(0))
        assertEquals("venció ayer", PrioritiesLogic.daysText(-1))
        assertEquals("venció hace 3 días", PrioritiesLogic.daysText(-3))
        assertEquals("4 de 15 entrevistas", PrioritiesLogic.progressText(PrioritiesLogic.views(PrioritiesData.parse(full, today), emptyList(), today)[0]))
        if (PrioritiesLogic.daysText(2) != "faltan 2 días") fail()
    }
}
