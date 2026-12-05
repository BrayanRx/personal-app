package pe.aura.wallpaper.mind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.text.Normalizer

/** v0.11: carpetas, nota por secciones, ejercicios genéricos y respuestas sin choques. Datos FICTICIOS. */
class MindV11Test {

    @get:Rule val tmp = TemporaryFolder()

    private val state = MindState.parse(
        """
        ```json
        { "version": 1, "vault": "Bóveda de prueba", "carpetaMente": "Mente",
          "ejercicios": [
            { "id": "retos-negocio", "nombre": "Retos de negocio", "carpeta": "Mente/Negocios",
              "retos": [ { "id": "2030-01-05", "fecha": "2030-01-05", "tema": "Kioscos de libros", "estado": "pendiente" } ] },
            { "id": "ingles", "nombre": "Inglés de práctica", "carpeta": "Mente/Inglés",
              "seccionRespuesta": "My answer", "seccionEvaluacion": "Corrección", "etiquetaVersion": "Versión corregida",
              "ejes": [ { "id": "precision", "nombre": "Precisión" }, { "id": "tono", "nombre": "Tono" } ],
              "campos": [ { "id": "texto", "etiqueta": "Tu correo", "lineas": 10 } ],
              "frases": [ { "en": "to follow up", "es": "hacer seguimiento", "fecha": "2030-01-05" },
                          { "en": "in the meantime", "es": "mientras tanto", "fecha": "2030-01-02" } ],
              "retos": [ { "id": "2030-01-05", "fecha": "2030-01-05", "tema": "Correo a un proveedor", "estado": "evaluado",
                           "puntaje": 7, "ejes": { "precision": 3, "tono": 4 },
                           "evaluacion": { "version": "Dear team, …", "motivos": { "precision": "Dos tiempos verbales mal." } } } ] },
            { "id": "calculo-mental", "nombre": "Cálculo mental", "carpeta": "Mente/Cálculo",
              "seccionRespuesta": "Mi cálculo", "seccionEvaluacion": "Revisión", "etiquetaVersion": "Solución",
              "ejes": [{ "id": "rapidez", "nombre": "Rapidez" }, { "id": "exactitud", "nombre": "Exactitud" }],
              "campos": [{ "id": "resultado", "etiqueta": "Resultado y pasos", "lineas": 4 }],
              "retos": [{ "id": "2030-01-05", "fecha": "2030-01-05", "tema": "Propinas de un grupo",
                          "nota": "Mente/Cálculo/2030-01-05 · Cálculo — Propinas.md", "estado": "pendiente" }] } ],
          "mejoresModelos": [
            { "titulo": "Kioscos de libros", "origen": "reto", "puntaje": 18, "rubros": ["Cultura"],
              "ejes": { "cliente": 4, "numeros": 3 }, "motivos": { "numeros": "Falta el costo del local." },
              "resumen": "Libros usados en estaciones.", "version": "Empezar con un solo kiosco.", "prueba": "Una feria de un día.",
              "nota": "Mente/Negocios/Modelos/Kioscos de libros.md", "fuente": "Mente/Negocios/2030-01-05 · Kioscos.md" } ] }
        ```
        """.trimIndent(),
    )
    private val biz = state.exercise("retos-negocio")!!
    private val ingles = state.exercise("ingles")!!
    private val calc = state.exercise("calculo-mental")!!

    // ---------- Markdown ----------

    private val note = """
        ---
        tags: [mente]
        fecha: 2030-01-05
        ---
        # Propinas de un grupo

        ## Tendencia
        Un **grupo** de *cinco* paga ${'$'}48 con ==10 %== de propina. Ver [[Cálculo rápido|el truco]] y [[Atajos#Porcentajes|porcentajes]].

        > [!tip] Pista
        > Redondea primero.

        > [!note]- Plegable
        > Oculto al inicio.

        ```dataview
        TABLE fecha FROM "Mente"
        ```

        ## Mi cálculo

        ## Revisión
        | Eje | Puntaje |
        |---|---|
        | Rapidez | 4 |
        | [[Exactitud\|exactitud]] | 3 |

        - uno
          - uno punto uno
        1. primero
        2. segundo

        ## Fuentes
        - https://example.com/propinas
    """.trimIndent()

    @Test fun splitNoteIntoSections() {
        val sections = NoteDoc.sections(note)
        assertEquals(listOf("Tendencia", "Mi cálculo", "Revisión", "Fuentes"), sections.map { it.title })
        assertFalse(sections.any { it.body.contains("tags:") })                         // sin frontmatter
        assertFalse(sections.any { it.body.contains("# Propinas de un grupo") })        // el H1 no es sección

        val blocks = Markdown.parse(sections[0].body)
        val callouts = blocks.filterIsInstance<MdBlock.Callout>()
        assertEquals(listOf("tip", "note"), callouts.map { it.kind })
        assertEquals("Pista", callouts[0].title); assertTrue(callouts[0].open); assertFalse(callouts[0].foldable)
        assertTrue(callouts[1].foldable); assertFalse(callouts[1].open)
        assertEquals(MdBlock.Paragraph("Redondea primero."), callouts[0].blocks.single())
        assertEquals(MdBlock.Hidden("dataview"), blocks.last())                          // dataview oculto

        val spans = Inline.parse((blocks[0] as MdBlock.Paragraph).text)
        assertTrue(spans.any { it.text == "grupo" && it.bold })
        assertTrue(spans.any { it.text == "cinco" && it.italic })
        assertTrue(spans.any { it.text == "10 %" && it.highlight })
        assertEquals(MdSpan("el truco", link = MdLink.Wiki("Cálculo rápido", null)), spans.first { it.text == "el truco" })
        val heading = spans.first { it.text == "porcentajes" }.link as MdLink.Wiki
        assertEquals("Atajos#Porcentajes", heading.target)
        assertEquals("Atajos › Porcentajes", Inline.parse("[[Atajos#Porcentajes]]").single().text)
        assertEquals(MdLink.Wiki("Imagen.png", null), Inline.parse("![[Imagen.png]]").single().link)

        val rev = Markdown.parse(sections[2].body)
        val table = rev[0] as MdBlock.Table
        assertEquals(listOf("Eje", "Puntaje"), table.header)
        assertEquals(listOf("[[Exactitud|exactitud]]", "3"), table.rows[1])
        val list = rev[1] as MdBlock.MdList
        assertEquals(listOf(0, 1, 0, 0), list.items.map { it.level })
        assertEquals(listOf(false, false, true, true), list.items.map { it.ordered })
        assertEquals(2, list.items.last().number)
        assertEquals(MdLink.Url("https://example.com/propinas"), Inline.parse("https://example.com/propinas").single().link)
    }

    // ---------- Rutas ----------

    @Test fun resolvePathInMindFolder() {
        val target = "Mente/Cálculo/2030-01-05 · Cálculo — Propinas.md"
        val segs = MindPaths.segments(target, state.carpetaMente)
        assertEquals(listOf("Cálculo", "2030-01-05 · Cálculo — Propinas.md"), segs)
        // Árbol ficticio; el proveedor puede devolver nombres en NFD.
        val nfd = Normalizer.normalize("Cálculo", Normalizer.Form.NFD)
        val tree = mapOf(
            "/" to listOf("Inglés", nfd, "Mente — estado.md"),
            "/$nfd" to listOf("2030-01-05 · Cálculo - Propinas.md", "2030-01-05 · Cálculo — Propinas.md"),
        )
        val children = { n: String -> tree[n].orEmpty().map { it to (if (n == "/") "/$it" else "$n/$it") } }
        assertEquals("/$nfd/2030-01-05 · Cálculo — Propinas.md", MindPaths.resolve("/", segs, children))
        assertNull(MindPaths.resolve("/", MindPaths.segments("Mente/Cálculo/Otra.md", "Mente"), children))
        assertEquals(listOf("Cálculo", "Nota"), MindPaths.segments("/Cálculo/Nota", "Mente"))     // sin prefijo
    }

    // ---------- Ejercicios genéricos ----------

    @Test fun calculoMentalWithoutSpecificCode() {
        assertEquals(listOf(Field("resultado", "Resultado y pasos", 4)), calc.fields)
        assertEquals(10, calc.maxScore)
        val c = MindLogic.last(calc)!!
        val pending = MindScreens.challenge(calc, c, Estado.PENDIENTE, note, null)
        assertEquals(SectionKind.FORM, pending.first { it.title == "Mi cálculo" }.kind)
        assertEquals(1, pending.count { it.kind == SectionKind.FORM })
        assertFalse(pending.first { it.title == "Fuentes" }.open)
        assertTrue(pending.first { it.title == "Tendencia" }.open)

        val evaluated = c.copy(estado = Estado.EVALUADO, puntaje = 7, ejes = mapOf("rapidez" to 4, "exactitud" to 3),
            evaluacion = Evaluation("Total S/ 52,80.", mapOf("exactitud" to "Se olvidó redondear."), null))
        val ev = MindScreens.challenge(calc, evaluated, Estado.EVALUADO, note, null).first { it.kind == SectionKind.EVALUATION }
        assertEquals("Revisión", ev.title)
        assertEquals(listOf("Rapidez", "Exactitud"), ev.rubric.map { it.nombre })
        assertEquals("Se olvidó redondear.", ev.rubric[1].motivo)
        assertTrue(ev.markdown.contains("| Rapidez | 4 |"))                                 // y debajo, el markdown de la nota

        // Sin nota: lo del JSON en las mismas secciones.
        val fallback = MindScreens.challenge(calc, evaluated, Estado.EVALUADO, null, Answer(mapOf("resultado" to "S/ 52,80")))
        assertEquals(listOf("Mi cálculo", "Revisión"), fallback.map { it.title })
        assertEquals("**Resultado y pasos**\nS/ 52,80", fallback[0].markdown)
        assertTrue(fallback[1].markdown.contains("**Solución**\nTotal S/ 52,80."))
        assertEquals("exactitud", MindLogic.weakestOf(evaluated))
        assertEquals("Exactitud", MindLogic.tipFor(calc, evaluated))
    }

    @Test fun englishUsesItsOwnFieldsAndAxes() {
        assertEquals(listOf("Tu correo"), ingles.fields.map { it.etiqueta })
        assertFalse(ingles.fields.any { it.etiqueta == "Cliente" })
        assertEquals(listOf("Cliente", "Cómo cobras + números"), biz.fields.take(2).map { it.etiqueta })   // compatibilidad
        val c = MindLogic.last(ingles)!!
        assertEquals("Precisión", MindLogic.tipFor(ingles, c))
        assertEquals(listOf("Precisión", "Tono"), MindLogic.rubric(ingles, c).map { it.nombre })
        assertEquals("Versión corregida", ingles.etiquetaVersion)
        assertEquals(listOf("to follow up"), MindScreens.phrases(ingles, "SEGUIMIENTO").map { it.en })
        assertEquals(listOf("to follow up", "in the meantime"), MindScreens.phrases(ingles, "").map { it.en })
    }

    // ---------- Respuestas sin choques ----------

    @Test fun sameChallengeIdInTwoExercisesDoesNotCollide() {
        val old = "# Respuestas\n\n```json\n{ \"version\": 1, \"respuestas\": { \"2030-01-01\": { \"cliente\": \"Vecinos\", \"enviado\": \"2030-01-01T10:00:00-05:00\" } } }\n```\n"
        val a = Answer(mapOf("resultado" to "S/ 52,80"))
        val b = Answer(mapOf("texto" to "Dear team"))
        val out = AnswersNote.merge(AnswersNote.merge(old, "calculo-mental", "2030-01-05", a), "ingles", "2030-01-05", b)
        val parsed = AnswersNote.parse(out)
        assertEquals(a, parsed["calculo-mental"]!!["2030-01-05"])
        assertEquals(b, parsed["ingles"]!!["2030-01-05"])
        assertEquals("Vecinos", parsed["retos-negocio"]!!["2030-01-01"]!!["cliente"])          // formato viejo migrado
        assertFalse(org.json.JSONObject(pe.aura.wallpaper.data.NoteJson.extract(out)).getJSONObject("respuestas").has("2030-01-01"))
        assertTrue(out.startsWith("# Respuestas\n\n```json\n"))

        val local = MindLocal(tmp.root)
        val kCalc = MindLogic.localKey(calc, MindLogic.last(calc)!!)
        val kIng = MindLogic.localKey(ingles, MindLogic.last(ingles)!!)
        assertEquals("calculo-mental/2030-01-05", kCalc)
        local.saveDraft(kCalc, a); local.saveDraft(kIng, b)
        assertEquals(a, MindLocal(tmp.root).draft(kCalc)); assertEquals(b, MindLocal(tmp.root).draft(kIng))
        local.markSent(kCalc, a)
        assertEquals(b, MindLocal(tmp.root).draft(kIng))                                     // el otro borrador sigue
        assertEquals(setOf(kCalc), MindLocal(tmp.root).sent().keys)
    }

    // ---------- Navegación ----------

    @Test fun navigationStack() {
        var nav = MindNav()
        assertFalse(nav.canPop)
        nav = nav.push(MindRoute.Ex("calculo-mental")).push(MindRoute.Challenge("calculo-mental", "2030-01-05"))
        assertEquals(listOf("Mente", "Cálculo mental", "Propinas de un grupo"), nav.crumbs(state))
        assertEquals(MindRoute.Ex("calculo-mental"), nav.pop().current)
        assertEquals(MindNav(), nav.popTo(0))
        assertEquals(nav, MindNav.decode(nav.encode()))                                       // sobrevive a rotar
        assertEquals(listOf(MindRoute.Root, MindRoute.Ex("ingles")), MindNav.forExercise("ingles").stack)
        assertEquals(MindNav(), MindNav.decode(listOf("basura")))
        // Si el reto ya no existe, se queda en la carpeta del ejercicio.
        val gone = MindNav().push(MindRoute.Ex("ingles")).push(MindRoute.Challenge("ingles", "no-existe"))
        assertEquals(MindRoute.Ex("ingles"), gone.validated(state).current)

        val folder = MindScreens.folder(state, biz)
        assertEquals(FolderItem.Summary, folder.first())
        assertTrue((folder[1] as FolderItem.Item).current)
        assertEquals(FolderItem.Models, folder.last())                                        // solo en retos-negocio
        assertFalse(MindScreens.folder(state, calc).contains(FolderItem.Models))
        assertEquals(FolderItem.Phrases, MindScreens.folder(state, ingles).last())
    }

    // ---------- Mejores modelos ----------

    @Test fun modelFallbackWithoutPermission() {
        val m = state.modelsFor(biz).single()
        assertTrue(state.modelsFor(ingles).isEmpty())
        assertEquals("Mente/Negocios/Modelos/Kioscos de libros.md", m.nota)
        assertEquals("Mente/Negocios/2030-01-05 · Kioscos.md", m.fuente)
        val s = MindScreens.model(biz, m, null)
        assertEquals(listOf("Resumen", "Desglose del puntaje", "Versión realista", "Prueba barata"), s.map { it.title })
        assertEquals("Falta el costo del local.", s[1].rubric.first { it.id == "numeros" }.motivo)
        assertEquals("números", s[1].rubric.first { it.id == "numeros" }.nombre)
        assertEquals("Una feria de un día.", s[3].markdown)
        val withNote = MindScreens.model(biz, m, "# Kioscos\n## Desglose del puntaje\n| a | b |\n|---|---|\n## Origen\n[[Kioscos]]")
        assertEquals(SectionKind.EVALUATION, withNote[0].kind)
        assertEquals(listOf("Desglose del puntaje", "Origen"), withNote.map { it.title })
    }
}
