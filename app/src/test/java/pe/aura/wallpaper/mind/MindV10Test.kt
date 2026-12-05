package pe.aura.wallpaper.mind

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pe.aura.wallpaper.data.NoteJson

/** v0.10: responder y enviar desde Aura, vistas por estado y ranking. Datos FICTICIOS. */
class MindV10Test {

    @get:Rule val tmp = TemporaryFolder()

    private val answer = Answer("Oficinas pequeñas", "S/ 20 por kilo", "Más gente vuelve a la oficina", "Ruta propia", "Un competidor más barato", "Diez pedidos en una semana")

    @Test fun sendKeepsOtherAnswersAndTheRestOfTheNote() {
        val note = """
            # Mente — respuestas desde Aura

            Texto que escribió Claude y no se toca.

            ```json
            { "version": 1, "respuestas": { "r1": { "cliente": "Vecinos", "numeros": "S/ 5", "momento": "a", "ventaja": "b", "riesgo": "c", "prueba": "d", "enviado": "2026-11-20T10:00:00-05:00", "extra": "se conserva" } } }
            ```

            ## Notas al pie
            - también se conserva
        """.trimIndent()
        val sent = answer.copy(enviado = "2026-12-01T19:30:00-05:00")
        val out = AnswersNote.merge(note, "r2", sent)

        assertTrue(out.startsWith("# Mente — respuestas desde Aura\n\nTexto que escribió Claude y no se toca.\n\n```json\n"))
        assertTrue(out.endsWith("```\n\n## Notas al pie\n- también se conserva"))
        val parsed = AnswersNote.parse(out)
        assertEquals(setOf("r1", "r2"), parsed.keys)
        assertEquals("Vecinos", parsed["r1"]!!.cliente)
        assertEquals(sent, parsed["r2"])
        assertEquals("se conserva", JSONObject(NoteJson.extract(out)).getJSONObject("respuestas").getJSONObject("r1").getString("extra"))
        assertTrue(out.contains("\"numeros\": \"S/ 20 por kilo\""))   // legible: sin escapar "/"

        // Reenviar el mismo reto lo reemplaza, no lo duplica.
        val again = AnswersNote.merge(out, "r2", sent.copy(prueba = "Cinco pedidos"))
        assertEquals("Cinco pedidos", AnswersNote.parse(again)["r2"]!!.prueba)
        assertEquals(2, AnswersNote.parse(again).size)
    }

    @Test fun sendToNoteWithoutJsonAddsABlock() {
        val out = AnswersNote.merge("# Mi nota\n\nSin bloque todavía.", "r9", answer)
        assertTrue(out.startsWith("# Mi nota\n\nSin bloque todavía.\n\n```json\n"))
        assertEquals(answer, AnswersNote.parse(out)["r9"])
        assertEquals(1, JSONObject(NoteJson.extract(out)).getInt("version"))
        assertEquals(answer, AnswersNote.parse(AnswersNote.merge(null, "r9", answer))["r9"])
    }

    @Test(expected = Exception::class)
    fun invalidJsonIsNotOverwritten() {
        AnswersNote.merge("```json\n{ roto\n```", "r1", answer)
    }

    @Test fun answersNoteName() {
        assertTrue(AnswersNote.matches("Mente — respuestas desde Aura.md"))
        assertTrue(AnswersNote.matches("mente - respuestas desde aura.md"))
        assertFalse(AnswersNote.matches("Mente — estado para la app Aura.md"))
    }

    @Test fun draftSurvivesClosingTheApp() {
        MindLocal(tmp.root).saveDraft("practica/r2", Answer(cliente = "Oficinas", numeros = "S/ 10"))
        val reopened = MindLocal(tmp.root)                    // otra instancia = app reabierta
        assertEquals(Answer(cliente = "Oficinas", numeros = "S/ 10"), reopened.draft("practica/r2"))
        reopened.markSent("practica/r2", "r2", answer)
        assertNull(MindLocal(tmp.root).draft("practica/r2"))  // al enviar se borra el borrador
        assertEquals(answer, MindLocal(tmp.root).sent()["r2"])
        reopened.saveDraft("otro/x", Answer())                // borrador vacío no se guarda
        assertNull(reopened.draft("otro/x"))
    }

    private fun state(retos: String, extraRoot: String = "") = MindState.parse(
        """{ "vault": "Mi Bóveda", $extraRoot "ejercicios": [ { "id": "negocios", "nombre": "Retos de negocio",
             "promptNuevo": "NUEVO", "promptEvaluar": "EVALUAR", "promptPista": "PISTA", "retos": [ $retos ] } ] }""",
    )

    private val full = """{ "id": "r3", "fecha": "2026-12-01", "tema": "Lavandería por suscripción", "nota": "Retos/r3.md",
        "estado": "evaluado", "puntaje": 16,
        "ejes": { "cliente": 4, "numeros": 2, "momento": 3, "ventaja": 3, "riesgo": 4 },
        "tendencia": "Más personas viven solas en departamentos pequeños.",
        "pregunta": "¿Quién pagaría cada semana?",
        "respuesta": { "cliente": "Oficinas pequeñas", "numeros": "S/ 20 por kilo", "momento": "x", "ventaja": "y", "riesgo": "z", "prueba": "w" },
        "evaluacion": { "realista": "Empezar con un solo edificio.", "motivos": { "numeros": "Falta el costo por pedido." }, "proxima": "Calcula el margen." } }"""

    @Test fun viewsForEachState() {
        val ex = state(full).ejercicios.single()
        val c = MindLogic.last(ex)!!
        assertEquals(Estado.EVALUADO, MindLogic.view(ex, c, emptySet()))
        assertEquals("Lavandería por suscripción", c.tema)
        assertEquals("¿Quién pagaría cada semana?", c.pregunta)
        assertEquals("Oficinas pequeñas", c.respuesta!!.cliente)
        assertEquals("Empezar con un solo edificio.", c.evaluacion!!.realista)
        assertEquals("Calcula el margen.", MindLogic.tipFor(c))
        assertEquals("numeros", MindLogic.weakestOf(c))
        assertEquals("números", MindLogic.axisLabel(MindLogic.weakestAxis(ex)!!))  // con tilde
        val rubric = MindLogic.rubric(c)
        assertEquals(5, rubric.size)
        assertEquals(Triple("numeros", 2, "Falta el costo por pedido."), rubric.first { it.first == "numeros" })

        val pend = state("""{ "id": "r4", "fecha": "2026-12-03", "tema": "Comida para mascotas", "estado": "pendiente" }""").ejercicios.single()
        val p = MindLogic.last(pend)!!
        assertEquals(Estado.PENDIENTE, MindLogic.view(pend, p, emptySet()))
        // Enviado desde Aura: se ve como respondido con la respuesta local hasta que la nota se actualice.
        assertEquals(Estado.RESPONDIDO, MindLogic.view(pend, p, setOf(MindLogic.localKey(pend, p))))
        assertEquals(answer, MindLogic.answerFor(p, mapOf("r4" to answer)))
        assertNull(MindLogic.answerFor(p, emptyMap()))

        val resp = state("""{ "id": "r5", "tema": "Clases en línea", "estado": "respondido", "respuesta": "Texto libre" }""").ejercicios.single()
        val r = MindLogic.last(resp)!!
        assertEquals(Estado.RESPONDIDO, MindLogic.view(resp, r, emptySet()))
        assertEquals("Texto libre", r.respuesta!!.texto)
        // La respuesta de la nota manda sobre la local.
        assertEquals("Texto libre", MindLogic.answerFor(r, mapOf("r5" to answer))!!.texto)
    }

    @Test fun missingNewFieldsDoNotBreak() {
        val ex = state("""{ "id": "r1", "fecha": "2026-11-01", "tema": "Viejo", "estado": "evaluado", "puntaje": 12, "ejes": { "riesgo": 2 } },
                          { "id": "r2", "fecha": "2026-11-10", "tema": "Nuevo", "estado": "pendiente", "evaluacion": {}, "respuesta": {} }""").ejercicios.single()
        val c = MindLogic.last(ex)!!
        assertNull(c.tendencia); assertNull(c.pregunta); assertNull(c.respuesta); assertNull(c.evaluacion)
        assertEquals(listOf("Viejo"), MindLogic.history(ex).map { it.tema })
        assertEquals("riesgo", MindLogic.tipFor(MindLogic.history(ex).single()))
        assertTrue(state("").mejoresModelos.isEmpty())
    }

    @Test fun rankingFilterAndOrder() {
        val s = state(
            "",
            """ "mejoresModelos": [
                { "titulo": "Huertos en azoteas", "origen": "registro", "puntaje": 15, "rubros": ["Agro", "Ciudad"] },
                { "titulo": "Lavandería por suscripción", "origen": "reto", "fecha": "2026-12-01", "puntaje": 19, "rubros": ["Servicios", "Ciudad"],
                  "ejes": { "numeros": 3 }, "resumen": "Recojo semanal.", "nota": "Retos/r3.md" },
                { "titulo": "Tutorías por audio", "origen": "claude", "puntaje": 21, "rubros": ["Educación"] },
                { "titulo": "Sin puntaje", "origen": "otro" },
                "no es objeto"
            ], """,
        )
        val m = s.mejoresModelos
        assertEquals(4, m.size)
        assertEquals(listOf("Tutorías por audio", "Lavandería por suscripción", "Huertos en azoteas", "Sin puntaje"), MindLogic.rank(m, null).map { it.titulo })
        assertEquals(listOf("Lavandería por suscripción", "Huertos en azoteas"), MindLogic.rank(m, "ciudad").map { it.titulo })
        assertEquals(listOf("Agro", "Ciudad", "Servicios", "Educación"), MindLogic.rubros(m))
        assertEquals(listOf("Tu idea", "Reto", "Idea de Claude", "Otro"), m.map { MindLogic.originLabel(it.origen) })
        assertEquals("Recojo semanal.", m[1].resumen)
        assertNull(m[0].nota)
    }
}
