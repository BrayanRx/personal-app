package pe.aura.wallpaper

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Privacidad: el repo es público y no debe contener datos personales del usuario
 * (nombres de bancos, personas y proyectos, ni montos reales de su presupuesto).
 *
 * La lista se guarda como hashes SHA-256 para no volver a publicar esos datos aquí.
 * - Palabras: se buscan en todos los archivos de texto del repo.
 * - Montos: se buscan en documentación, tests y assets (donde viven los ejemplos); el código
 *   puede usar números como duraciones o tamaños sin que sean montos.
 */
class PrivacyTest {

    private val forbiddenWords = setOf(
        "bdae5d555cce9e9bb1828b74b1dfa90f1c3a65d5ed322e06c3e38609b7f4823f",
        "6c40651d4680d8b172385983fc4066abec99c001df4882dbbbd327f84a7c6348",
        "c1be327a1a5ef09f904942144ece921e0b8a9bc9640296a517e6be2858a8d9c7",
        "0a98f7946dbbc05261d62a340b8a1d00a99bf298ad781cdd868ad27f75cd27e9",
        "97da5be440bba77decf3bdad872c24ac3cd490e40e7917c4c43a680d61980f3e",
        "99ae689f2aa6826fc61f90aa98f91010fa5c8cbb437722f67eec40ecccb2a2ca",
        "e0e0de58e6b306fe7311f86e18fa173f82f99444582ff2688780780aa731c577",
        "9ea0117f32fc2469dd19f9aaa432b618397225ff3e20256e97662612c1328f53",
    )

    private val forbiddenAmounts = setOf(
        "b0b03d744a85f4459c71437fe196dd925a299a06ae7a425615c903c97c36b8fb",
        "a037a7dfaf26abe1265bd5d51447be3bb1fdaef7c4c7a14bcf0d819818fb80b0",
        "92f3c34650437f1ddf6b2f2e3f4d240e6e3755bace50d44b7a3fda82332a942b",
        "40510175845988f13f6162ed8526f0b09f73384467fa855e1e79b44a56562a58",
        "050a010ce24d0896056e9a36a1940738d38f469d644b3682cfcc47569739c525",
        "2099a9b5f777e242d1f9e19d27e232cc71e2fa7964fc988a319fce5671ca7f73",
        "a3af7b3808c4cf72478d05c9bab9c0d47e31c1d2cb3a29e7481669f7ea278c4e",
        "023849c38925e2af028a2eb4e1dc41afd7dc7a238195c1c2ae00438d1dae00e1",
        "8d23cf6c86e834a7aa6eded54c26ce2bb2e74903538c61bdd5d2197997ab2f72",
        "f626051bc94422f26f4b774a2bca105e122df36a2f32f51bd7ee470daa620b0b",
        "3d34f102d1708fc5edd3111144f78764b4d7b745cb5450815780545495df1e68",
        "26d228663f13a88592a12d16cf9587caab0388b262d6d9f126ed62f9333aca94",
        "64d095f2fecfdeb907dae5403b10966c4ae755b7598aa078cb932e345bd0b5d0",
    )

    private fun sha256(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private val skipDirs = setOf(".git", "build", ".gradle", ".idea", ".kotlin")
    private val binary = setOf("ttf", "otf", "jar", "png", "jpg", "jpeg", "webp", "gif", "jks", "keystore", "apk", "zip")

    private fun textFiles(): List<File> = root.walkTopDown()
        .onEnter { it.name !in skipDirs }
        .filter { it.isFile && it.extension.lowercase() !in binary && it.name !in setOf("gradlew", "gradlew.bat") }
        .toList()

    private fun isExampleFile(f: File): Boolean {
        val rel = f.relativeTo(root).invariantSeparatorsPath
        return rel.endsWith(".md") || rel.startsWith("app/src/test/") || rel.startsWith("app/src/main/assets/") || rel.startsWith("docs/")
    }

    @Test fun noPersonalNamesAnywhere() {
        val hits = textFiles().flatMap { f ->
            f.readText().split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.isNotEmpty() && sha256(it.lowercase()) in forbiddenWords }
                .map { "${f.relativeTo(root)}: «${it}»" }
        }
        assertTrue("Datos personales en el repo:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test fun noPersonalAmountsInExamples() {
        // "3 000", "3.000", "3 000" con espacio duro y "3000" cuentan igual.
        val number = Regex("\\d+(?:[ \u00A0.,]\\d{3})*")
        val hits = textFiles().filter(::isExampleFile).flatMap { f ->
            number.findAll(f.readText()).map { it.value.filter(Char::isDigit) }
                .filter { sha256(it) in forbiddenAmounts }
                .map { "${f.relativeTo(root)}: $it" }
                .toList()
        }
        assertTrue("Montos personales en ejemplos:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
