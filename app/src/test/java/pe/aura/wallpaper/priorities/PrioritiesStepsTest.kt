package pe.aura.wallpaper.priorities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Desglose de pasos ("detalle"). Datos ficticios. */
class PrioritiesStepsTest {

    private val today = LocalDate.of(2030, 3, 5)
    private val actualizado = LocalDate.of(2030, 3, 2)

    private fun note(detalle: String?) = """
        ```json
        { "version": 1, "actualizado": "2030-03-02", "prioridades": [
          { "id": "lanzamiento", "titulo": "Publicar la versión beta", "fecha": "2030-03-10", "meta": 1, "unidad": "hecho"
            ${detalle?.let { ", \"detalle\": $it" } ?: ""} } ] }
        ```
    """.trimIndent()

    private val mixed = """[ { "texto": "Cerrar el formulario de alta", "hecho": true },
        { "texto": "Probar con 3 usuarios", "hecho": false },
        "Escribir la nota de lanzamiento" ]"""

    private fun prio(detalle: String?) = PrioritiesData.parse(note(detalle), today).prioridades.single()

    private fun step(id: String, texto: String, hecho: Boolean, at: String) =
        Move(id, "lanzamiento", LocalDateTime.parse(at), MoveKind.PASO, texto, hecho)

    private fun done(p: Priority, moves: List<Move> = emptyList()) =
        PrioritiesLogic.steps(p, moves, actualizado).filter { it.hecho }.map { it.texto }.toSet()

    // ---------- Parseo ----------

    @Test fun parsesTexts() {
        val d = prio("""["Diseñar la portada", "  Subir la tienda  ", ""]""").detalle
        assertEquals(listOf(Step("Diseñar la portada"), Step("Subir la tienda")), d)
    }

    @Test fun parsesObjects() {
        val d = prio("""[{"texto":"Diseñar la portada","hecho":true},{"texto":"Subir la tienda"},{"hecho":true}]""").detalle
        assertEquals(listOf(Step("Diseñar la portada", true), Step("Subir la tienda", false)), d)
    }

    @Test fun parsesMixAndDropsDuplicates() {
        val d = prio(mixed.replace("]", ", \"probar con 3 USUARIOS.\" ]")).detalle
        assertEquals(
            listOf(Step("Cerrar el formulario de alta", true), Step("Probar con 3 usuarios"), Step("Escribir la nota de lanzamiento")),
            d,
        )
    }

    @Test fun emptyAndAbsentShowNothing() {
        assertTrue(prio("[]").detalle.isEmpty())
        assertTrue(prio(null).detalle.isEmpty())
        val v = PrioritiesLogic.view(prio(null), emptyList(), actualizado, today)
        assertTrue(v.pasos.isEmpty())
        assertEquals(0, v.pasosHechos)
    }

    @Test fun keyNormalizesCaseAccentsSpacesAndFinalDot() {
        assertEquals(Step.key("Revisar el menú"), Step.key("  revisar  EL menu. "))
        assertFalse(Step.key("Revisar el menú") == Step.key("Revisar el menú nuevo"))
    }

    // ---------- Estado ----------

    @Test fun doneByJson() {
        assertEquals(setOf("Cerrar el formulario de alta"), done(prio(mixed)))
    }

    @Test fun doneByMoveAfterActualizado() {
        val moves = listOf(
            step("s1", "probar con 3 usuarios", true, "2030-03-03T10:00"),
            step("s0", "Escribir la nota de lanzamiento", true, "2030-03-02T18:00"), // mismo día que "actualizado": ya incluido
            step("s9", "Paso que ya no existe", true, "2030-03-03T11:00"),
        )
        assertEquals(setOf("Cerrar el formulario de alta", "Probar con 3 usuarios"), done(prio(mixed), moves))
    }

    @Test fun moveUnchecksStepDoneInJsonAndLastMoveWins() {
        val p = prio(mixed)
        val uncheck = step("u1", "Cerrar el formulario de alta", false, "2030-03-03T09:00")
        assertEquals(emptySet<String>(), done(p, listOf(uncheck)))
        val recheck = step("u2", "Cerrar el formulario de alta", true, "2030-03-04T09:00")
        assertEquals(setOf("Cerrar el formulario de alta"), done(p, listOf(recheck, uncheck)))
    }

    @Test fun stepsDoNotChangeNumericProgress() {
        val moves = listOf(step("a", "Probar con 3 usuarios", true, "2030-03-03T10:00"), step("b", "Escribir la nota de lanzamiento", true, "2030-03-03T11:00"))
        val v = PrioritiesLogic.view(prio(mixed), moves, actualizado, today)
        assertEquals(0.0, v.avance, 0.0)
        assertEquals(3, v.pasosHechos)
    }

    @Test fun reorderingStepsKeepsWhatIsDone() {
        val moves = listOf(step("a", "Escribir la nota de lanzamiento", true, "2030-03-03T10:00"))
        val reordered = """[ "Escribir la nota de lanzamiento", { "texto": "Probar con 3 usuarios", "hecho": false },
            { "texto": "Cerrar el formulario de alta", "hecho": true } ]"""
        assertEquals(done(prio(mixed), moves), done(prio(reordered), moves))
        assertEquals(listOf("Escribir la nota de lanzamiento", "Probar con 3 usuarios", "Cerrar el formulario de alta"),
            PrioritiesLogic.steps(prio(reordered), moves, actualizado).map { it.texto })
    }

    @Test fun displayPutsDoneLast() {
        val shown = PrioritiesLogic.stepsForDisplay(PrioritiesLogic.steps(prio(mixed), emptyList(), actualizado))
        assertEquals(listOf("Probar con 3 usuarios", "Escribir la nota de lanzamiento", "Cerrar el formulario de alta"), shown.map { it.texto })
    }

    // ---------- Registro ----------

    @Test fun ledgerRoundTripWithStepMoves() {
        val data = PrioritiesData.parse(note(mixed), today)
        val moves = listOf(
            Move("m1", "lanzamiento", LocalDateTime.parse("2030-03-03T08:00"), MoveKind.SUMA, "Equipo Delta"),
            step("p1", "Probar con 3 usuarios", true, "2030-03-03T09:15"),
            step("p2", "Cerrar el formulario de alta", false, "2030-03-04T10:30"),
        )
        val md = PrioritiesLedger.markdown(data, moves, today, LocalDateTime.of(2030, 3, 5, 12, 0))
        assertTrue(md.contains("## Pasos"))
        assertTrue(md.contains("- **Publicar la versión beta** (lanzamiento): 1 de 3"))
        assertTrue(md.contains("    - [x] Probar con 3 usuarios"))
        assertTrue(md.contains("    - [ ] Cerrar el formulario de alta"))
        assertTrue(md.contains("| 2030-03-03 09:15 | lanzamiento | paso | Probar con 3 usuarios | hecho |"))
        assertTrue(md.contains("| 2030-03-04 10:30 | lanzamiento | paso | Cerrar el formulario de alta | no hecho |"))
        val back = PrioritiesLedger.parse(md)
        assertEquals(moves, back)
        assertEquals(
            PrioritiesLogic.steps(data.prioridades.single(), moves, data.actualizado),
            PrioritiesLogic.steps(data.prioridades.single(), back, data.actualizado),
        )
    }

    @Test fun ledgerWithoutStepsHasNoStepsSection() {
        val md = PrioritiesLedger.markdown(PrioritiesData.parse(note(null), today), emptyList(), today, LocalDateTime.of(2030, 3, 5, 12, 0))
        assertFalse(md.contains("## Pasos"))
    }
}
