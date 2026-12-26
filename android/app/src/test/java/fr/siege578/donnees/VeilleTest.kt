package fr.siege578.donnees

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class VeilleTest {
    private val memoire = object : Memoire { override var texte: String? = null }
    private val veille = Veille(memoire)

    private fun le(jour: Int, heure: Int, minute: Int = 30) = LocalDateTime.of(2026, 12, jour, heure, minute)

    @Test
    fun `les verifications commencent a 5 h 30`() {
        assertEquals(listOf(false, false, true, true), listOf(0, 4, 5, 23).map { veille.doitVerifier(le(26, it)) })
        assertEquals(false, veille.doitVerifier(le(26, 5, 29)))
    }

    @Test
    fun `cinq verifications par jour`() {
        val heures = generateSequence(prochaineVerification(le(26, 0))) { prochaineVerification(it) }.take(6).toList()
        assertEquals(listOf(le(26, 5), le(26, 10, 0), le(26, 12, 0), le(26, 16, 0), le(26, 20, 0), le(27, 5)), heures)
        assertEquals(le(26, 10, 0), prochaineVerification(le(26, 9, 59)))
    }

    @Test
    fun `une annonce arrete les verifications jusqu'au lendemain 5 h 30`() {
        assertEquals(0, veille.aAnnoncer(emptyMap(), le(26, 5)))
        assertEquals(true, veille.doitVerifier(le(26, 6)))
        assertEquals(2, veille.aAnnoncer(mapOf("2026-12-24" to 2), le(26, 6)))
        assertEquals(false, veille.doitVerifier(le(26, 7)))
        assertEquals(false, veille.doitVerifier(le(27, 4)))
        assertEquals(true, veille.doitVerifier(le(27, 5)))
    }

    @Test
    fun `une loi deja annoncee ne l'est pas deux fois, une de plus relance l'annonce`() {
        veille.aAnnoncer(mapOf("2026-12-24" to 2), le(26, 6))
        assertEquals(0, veille.aAnnoncer(mapOf("2026-12-24" to 2), le(27, 5)))
        assertEquals(3, veille.aAnnoncer(mapOf("2026-12-24" to 3), le(27, 6)))
    }

    @Test
    fun `une loi vue dans l'application n'est pas annoncee`() {
        veille.retenir(mapOf("2026-12-10" to 4, "2026-12-24" to 1))
        assertEquals(0, veille.aAnnoncer(mapOf("2026-12-24" to 1), le(26, 5)))
        assertEquals(true, veille.doitVerifier(le(26, 6)))
        assertEquals(1, veille.aAnnoncer(mapOf("2026-12-25" to 1), le(26, 6)))
    }

    @Test
    fun `un souvenir illisible est oublie`() {
        memoire.texte = "abîmé"
        assertEquals(true, veille.doitVerifier(le(26, 5)))
        assertEquals(1, veille.aAnnoncer(mapOf("2026-12-24" to 1), le(26, 5)))
    }
}
