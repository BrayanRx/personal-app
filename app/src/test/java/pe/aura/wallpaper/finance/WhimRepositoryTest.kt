package pe.aura.wallpaper.finance

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime

/** Guardado local y fusión con la nota de la bóveda. Datos FICTICIOS. */
class WhimRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun w(id: String, monto: Double) = Whim.create(monto, "Comida", 7, LocalDateTime.of(2030, 3, 4, 13, 0), id = id).getOrThrow()

    @Test fun upsertDeleteAndMergeFromVault() {
        val repo = WhimRepository(tmp.root)
        repo.upsert(w("a", 10.0)); repo.upsert(w("b", 20.0))
        repo.upsert(w("a", 12.0))                                   // editar reemplaza
        assertEquals(listOf(20.0, 12.0), WhimRepository(tmp.root).all().map { it.monto })
        repo.delete("b")
        // Al reinstalar: lo de la nota que no está localmente se suma; lo borrado no revive.
        assertEquals(1, repo.mergeMissing(listOf(w("a", 99.0), w("b", 20.0), w("c", 30.0))))
        assertEquals(setOf("a", "c"), repo.all().map { it.id }.toSet())
        assertEquals(12.0, repo.all().first { it.id == "a" }.monto, 1e-9)
        assertEquals(0, repo.mergeMissing(listOf(w("c", 30.0))))
    }
}
