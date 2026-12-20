package pe.aura.wallpaper.priorities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime

/** Datos ficticios. */
class PrioritiesRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val good = """{"actualizado":"2031-02-01","prioridades":[{"id":"taller","titulo":"Talleres de cerámica","fecha":"2031-02-28","meta":4}]}"""

    @Test fun invalidJsonDoesNotTouchLocalCopy() {
        val repo = PrioritiesRepository(tmp.root)
        assertEquals(1, repo.replace("```json\n$good\n```"))
        val before = repo.data()
        try { repo.replace("{ roto"); throw AssertionError("debía fallar") } catch (e: AssertionError) { throw e } catch (_: Exception) {}
        assertEquals(before, repo.data())
        assertEquals("taller", repo.data()!!.prioridades.single().id)
    }

    @Test fun movesPersistAndMergeWithoutDuplicates() {
        val repo = PrioritiesRepository(tmp.root)
        val a = Move("a", "taller", LocalDateTime.of(2031, 2, 2, 10, 0), MoveKind.SUMA, "Grupo Norte")
        repo.add(a)
        val b = Move("b", "taller", LocalDateTime.of(2031, 2, 3, 10, 0), MoveKind.RESTA)
        assertEquals(1, repo.mergeMissing(listOf(a, b, b)))
        assertEquals(listOf(a, b), PrioritiesRepository(tmp.root).moves())
        assertTrue(repo.mergeMissing(listOf(a)) == 0)
    }
}
