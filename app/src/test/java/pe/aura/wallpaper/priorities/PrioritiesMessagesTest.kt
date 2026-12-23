package pe.aura.wallpaper.priorities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Descripción, asunto y mensaje de los pasos. Datos ficticios. */
class PrioritiesMessagesTest {

    private val today = LocalDate.of(2030, 5, 6)
    private val actualizado = LocalDate.of(2030, 5, 4)

    private fun prio(detalle: String, principal: Boolean = false) = PrioritiesData.parse(
        """{ "actualizado": "2030-05-04", "prioridades": [ { "id": "feria", "titulo": "Preparar la feria de inventos",
            "fecha": "2030-05-20", "principal": $principal, "detalle": $detalle } ] }""",
        today,
    ).prioridades.single()

    private val full = """[ { "texto": "Escribir a Ana Ficticia", "hecho": false,
        "descripcion": "Por WhatsApp, antes del viernes.", "asunto": "Consulta breve",
        "mensaje": "Hola, Ana.\n\n¿Tienes 15 minutos el [día]?\nGracias." } ]"""

    // ---------- Parseo ----------

    @Test fun parsesAllThreeFields() {
        val st = prio(full).detalle.single()
        assertEquals("Escribir a Ana Ficticia", st.texto)
        assertEquals("Por WhatsApp, antes del viernes.", st.descripcion)
        assertEquals("Consulta breve", st.asunto)
        assertEquals("Hola, Ana.\n\n¿Tienes 15 minutos el [día]?\nGracias.", st.mensaje)
    }

    @Test fun parsesSomeEmptyAndAbsentFields() {
        val d = prio(
            """[ { "texto": "Reservar la sala", "mensaje": "Hola, ¿está libre el sábado?" },
                 { "texto": "Comprar cartulinas", "descripcion": "En la librería del centro.", "asunto": "  ", "mensaje": "" },
                 { "texto": "Imprimir carteles", "descripcion": null },
                 "Llevar la extensión" ]""",
        ).detalle
        assertEquals(Step("Reservar la sala", mensaje = "Hola, ¿está libre el sábado?"), d[0])
        assertEquals(Step("Comprar cartulinas", descripcion = "En la librería del centro."), d[1])
        assertEquals(Step("Imprimir carteles"), d[2])
        assertEquals(Step("Llevar la extensión"), d[3]) // texto simple: igual que en la 0.14
        val views = PrioritiesLogic.steps(prio("""["Llevar la extensión", {"texto":"Imprimir carteles"}]"""), emptyList(), actualizado)
        assertTrue(views.none { it.hasExtra })
        assertTrue(PrioritiesLogic.steps(prio(full), emptyList(), actualizado).single().hasExtra)
    }

    @Test fun keepsLineBreaks() {
        val st = prio("""[ { "texto": "Avisar al grupo", "mensaje": "  Línea 1\r\nLínea 2\n\n\nLínea 5  " } ]""").detalle.single()
        assertEquals("Línea 1\nLínea 2\n\n\nLínea 5", st.mensaje)
        // El asunto es de una línea.
        assertEquals("Hola grupo", prio("""[ { "texto": "x", "asunto": "Hola\n  grupo" } ]""").detalle.single().asunto)
    }

    // ---------- Estado ----------

    @Test fun changingMessageDoesNotChangeDone() {
        val moves = listOf(Move("m1", "feria", LocalDateTime.parse("2030-05-05T10:00"), MoveKind.PASO, "Escribir a Ana Ficticia", true))
        val before = PrioritiesLogic.steps(prio(full), moves, actualizado).single()
        val edited = full.replace("Consulta breve", "Otra consulta").replace("Por WhatsApp", "Por correo")
            .replace("¿Tienes 15 minutos el [día]?", "¿Nos vemos el lunes?")
        val after = PrioritiesLogic.steps(prio(edited), moves, actualizado).single()
        assertTrue(before.hecho)
        assertTrue(after.hecho)
        assertEquals(before.key, after.key)
        assertEquals("¿Nos vemos el lunes?", after.mensaje!!.lines()[2])
    }

    // ---------- Privacidad ----------

    @Test fun ledgerNeverContainsMessageSubjectOrDescription() {
        val data = PrioritiesData.parse(
            """{ "actualizado": "2030-05-04", "prioridades": [ { "id": "feria", "titulo": "Preparar la feria de inventos",
                "fecha": "2030-05-20", "detalle": $full } ] }""",
            today,
        )
        val moves = listOf(
            Move("m1", "feria", LocalDateTime.parse("2030-05-05T10:00"), MoveKind.PASO, "Escribir a Ana Ficticia", true),
            Move("m2", "feria", LocalDateTime.parse("2030-05-05T11:00"), MoveKind.SUMA, "Grupo Ficticio"),
        )
        val md = PrioritiesLedger.markdown(data, moves, today, LocalDateTime.of(2030, 5, 6, 9, 0))
        assertTrue(md.contains("Escribir a Ana Ficticia"))
        listOf("WhatsApp", "antes del viernes", "Consulta breve", "Hola, Ana", "15 minutos", "[día]", "Gracias").forEach {
            assertFalse("el registro no debe contener «$it»", md.contains(it))
        }
        // La línea del fondo tampoco.
        val line = PrioritiesLogic.wallpaperLine(PrioritiesLogic.views(data, moves, today))!!
        listOf("Consulta", "Hola", "WhatsApp").forEach { assertFalse(line.contains(it)) }
    }

    // ---------- Corchetes y paso destacado ----------

    @Test fun detectsBrackets() {
        assertEquals(listOf("[día]"), PrioritiesLogic.placeholders("¿Tienes 15 minutos el [día]?"))
        assertEquals(listOf("[nombre]", "[hora exacta]"), PrioritiesLogic.placeholders("Hola, [nombre].\nA las [hora exacta]."))
        assertTrue(PrioritiesLogic.hasPlaceholders("Te escribo por [motivo]"))
        assertFalse(PrioritiesLogic.hasPlaceholders("Sin huecos, todo listo."))
        assertFalse(PrioritiesLogic.hasPlaceholders("Corchetes vacíos [] o [   ] no cuentan"))
        assertFalse(PrioritiesLogic.hasPlaceholders("Abre [aquí\ny cierra] en otra línea"))
        assertFalse(PrioritiesLogic.hasPlaceholders(null))
    }

    @Test fun firstPendingStepWithMessage() {
        val detalle = """[ { "texto": "Paso hecho con mensaje", "hecho": true, "mensaje": "Ya enviado" },
            "Paso sin mensaje",
            { "texto": "Solo descripción", "descripcion": "Nada que copiar" },
            { "texto": "Escribir a Bruno Inventado", "mensaje": "Hola, Bruno." },
            { "texto": "Escribir a Carla Supuesta", "mensaje": "Hola, Carla." } ]"""
        val p = prio(detalle, principal = true)
        val v = PrioritiesLogic.view(p, emptyList(), actualizado, today)
        assertEquals("Escribir a Bruno Inventado", PrioritiesLogic.firstPendingWithMessage(v)!!.texto)
        // Marcado desde la app: pasa al siguiente.
        val moves = listOf(Move("m", "feria", LocalDateTime.parse("2030-05-05T08:00"), MoveKind.PASO, "escribir a bruno inventado", true))
        assertEquals("Escribir a Carla Supuesta", PrioritiesLogic.firstPendingWithMessage(PrioritiesLogic.view(p, moves, actualizado, today))!!.texto)
        // Sin pasos pendientes con mensaje: nada.
        assertNull(PrioritiesLogic.firstPendingWithMessage(PrioritiesLogic.view(prio("""["Uno", "Dos"]"""), emptyList(), actualizado, today)))
    }
}
