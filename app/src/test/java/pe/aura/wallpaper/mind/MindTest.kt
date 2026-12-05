package pe.aura.wallpaper.mind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pe.aura.wallpaper.sync.NoteFile
import pe.aura.wallpaper.sync.SyncCore
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Datos FICTICIOS: un ejercicio inventado con temas y puntajes inventados. */
class MindTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun note(retos: String) = """
        # Mente — estado (ejemplo)
        ```json
        { "version": 1, "vault": "Mi Bóveda",
          "ejercicios": [ { "id": "practica", "nombre": "Retos de práctica",
            "promptNuevo": "NUEVO", "promptEvaluar": "EVALUAR", "promptPista": "PISTA",
            "dias": ["lun", "jue"], "hora": "19:00",
            "retos": [ $retos ] } ] }
        ```
    """.trimIndent()

    private fun ex(retos: String) = MindState.parse(note(retos)).ejercicios.single()

    private val evaluado = """{ "id": "r1", "fecha": "2026-11-26", "tema": "Precio de un café", "nota": "Retos/r1.md",
        "estado": "evaluado", "puntaje": 17, "ejes": { "claridad": 4, "números": 2, "riesgos": 3 } }"""
    private val pendiente = """{ "id": "r2", "fecha": "2026-11-30", "tema": "Abrir una tienda", "nota": "Retos/r2.md", "estado": "pendiente" }"""
    private val respondido = """{ "id": "r2", "fecha": "2026-11-30", "tema": "Abrir una tienda", "nota": "Retos/r2.md", "estado": "respondido" }"""

    @Test fun nextStepForEachState() {
        val none = MindLogic.nextStep(ex(""))
        assertEquals(StepKind.NUEVO, none.kind); assertEquals("NUEVO", none.prompt)

        val pend = MindLogic.nextStep(ex("$evaluado, $pendiente"))
        assertEquals(StepKind.RESPONDER, pend.kind); assertEquals("PISTA", pend.prompt)
        assertEquals("Responde el reto: Abrir una tienda", pend.title)

        val resp = MindLogic.nextStep(ex("$evaluado, $respondido"))
        assertEquals(StepKind.EVALUAR, resp.kind); assertEquals("EVALUAR", resp.prompt)

        val eval = MindLogic.nextStep(ex(evaluado))
        assertEquals(StepKind.NUEVO, eval.kind); assertEquals("NUEVO", eval.prompt)

        // El último es el de fecha más reciente, aunque venga primero en la lista.
        assertEquals(StepKind.RESPONDER, MindLogic.nextStep(ex("$pendiente, $evaluado")).kind)
    }

    @Test fun answeredLocallyUntilTheNoteSaysOtherwise() {
        val e = ex("$evaluado, $pendiente")
        val key = MindLogic.localKey(e, MindLogic.last(e)!!)
        assertEquals(StepKind.EVALUAR, MindLogic.nextStep(e, setOf(key)).kind)
        // La nota manda: si ya llegó evaluado, el marcado local no cambia nada.
        val later = ex("$pendiente, " + evaluado.replace("2026-11-26", "2026-12-01"))
        assertEquals(StepKind.NUEVO, MindLogic.nextStep(later, setOf(key)).kind)
    }

    @Test fun obsidianUriEncodesSpacesAndAccents() {
        assertEquals(
            "obsidian://open?vault=Mi%20B%C3%B3veda&file=Retos%2FReto%20de%20pr%C3%A1ctica%20%E2%80%94%20caf%C3%A9.md",
            MindLogic.obsidianUri("Mi Bóveda", "Retos/Reto de práctica — café.md"),
        )
    }

    @Test fun averageOfLastFiveAndWeakestAxis() {
        val retos = listOf(10, 12, 14, 16, 18, 21).mapIndexed { i, s ->
            """{ "id": "e$i", "fecha": "2026-11-0${i + 1}", "tema": "T$i", "estado": "evaluado", "puntaje": $s }"""
        }.joinToString(", ")
        val e = ex("$retos, $evaluado")       // evaluado (26-nov, 17) es el más reciente
        assertEquals(listOf(10, 12, 14, 16, 18, 21, 17), MindLogic.scores(e))
        assertEquals(17.2, MindLogic.averageLast5(e)!!, 1e-9)  // 14,16,18,21,17
        assertEquals("números", MindLogic.weakestAxis(e))
        val tie = ex("""{ "id": "x", "fecha": "2026-11-01", "tema": "T", "estado": "evaluado", "puntaje": 12, "ejes": { "riesgos": 2, "claridad": 2 } }""")
        assertEquals("claridad", MindLogic.weakestAxis(tie))
        assertNull(MindLogic.averageLast5(ex(pendiente)))
    }

    @Test fun tolerantJson() {
        val s = MindState.parse(
            """{ "ejercicios": [ { "nombre": "Otro ejercicio" }, 7,
                 { "id": "raro", "retos": [ { "estado": "inventado", "puntaje": null, "ejes": { "a": 9 } }, "x" ] } ] }""",
        )
        assertNull(s.vault)
        assertEquals(2, s.ejercicios.size)
        val first = s.ejercicios[0]
        assertEquals(StepKind.NUEVO, MindLogic.nextStep(first).kind)
        assertNull(MindLogic.nextStep(first).prompt)              // sin prompt: la UI avisa
        val raro = s.ejercicios[1]
        assertEquals(StepKind.RESPONDER, MindLogic.nextStep(raro).kind) // estado desconocido = pendiente
        assertTrue(raro.retos.single().ejes.isEmpty())             // eje fuera de 1–5 se ignora
        assertNull(MindLogic.weakestAxis(raro))
    }

    @Test fun remindersRespectDaysCustomDaysAndTodaysChallenge() {
        val e = ex(evaluado)
        val thursday = LocalDate.of(2026, 12, 3)
        assertEquals(LocalTime.of(19, 0), e.hora)
        assertTrue(MindLogic.shouldRemind(e, thursday, emptySet()))
        assertFalse(MindLogic.shouldRemind(e, thursday.plusDays(1), emptySet()))      // viernes no
        assertFalse(MindLogic.shouldRemind(e, thursday, setOf(thursday)))             // agenda propia
        val asked = ex(pendiente.replace("2026-11-30", "2026-12-03"))
        assertFalse(MindLogic.shouldRemind(asked, thursday, emptySet()))              // ya se pidió hoy
        assertEquals(LocalDateTime.of(2026, 12, 7, 19, 0), MindLogic.nextReminder(e, thursday.atTime(20, 0)))
        assertEquals(thursday.atTime(19, 0), MindLogic.nextReminder(e, thursday.atTime(18, 0)))
        assertEquals("Toca retos de práctica: pide uno nuevo", MindLogic.reminderText(e))
        assertEquals("Tienes un reto sin responder: Abrir una tienda", MindLogic.reminderText(ex(pendiente)))
    }

    @Test fun syncMindNote() {
        val repo = MindRepository(tmp.root)
        val ok = listOf(NoteFile("Mente — estado para la app Aura.md", "m1") { note(evaluado) })
        val first = SyncCore.runMind(ok, repo, null, force = false)
        assertTrue(first.changed); assertEquals("m1", first.sig)
        assertEquals("Mi Bóveda", repo.state()!!.vault)
        assertFalse(SyncCore.runMind(ok, repo, "m1", force = false).changed)
        val before = File(tmp.root, "mind_state.json").readText()
        val bad = SyncCore.runMind(listOf(NoteFile("Mente - estado.md", "m2") { "```json\n{ roto\n```" }), repo, "m1", force = false)
        assertFalse(bad.changed); assertEquals("m1", bad.sig); assertTrue(bad.error!!.startsWith("Mente:"))
        assertEquals(before, File(tmp.root, "mind_state.json").readText())
        assertNull(SyncCore.runMind(emptyList(), repo, "m1", force = true).error)   // la nota es opcional
    }
}
