package fr.siege578.donnees

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LienPcloudTest {
    private val europe = LienPcloud("eapi.pcloud.com", "kZabc123")
    private val etatsUnis = LienPcloud("api.pcloud.com", "kZabc123")

    @Test
    fun `les formes de lien de lecture sont reconnues`() {
        val attendus = mapOf(
            "https://e.pcloud.com/#/publink?code=kZabc123" to europe,
            "https://e.pcloud.link/publink/show?code=kZabc123" to europe,
            "https://e1.pcloud.link/#page=publink&code=kZabc123" to europe,
            "https://u.pcloud.link/publink/show?code=kZabc123" to etatsUnis,
            "https://my.pcloud.com/publink/show?lang=fr&code=kZabc123" to etatsUnis,
            "https://e.pc.cd/kZabc123" to europe,
            "https://u.pc.cd/kZabc123" to etatsUnis,
            "  https://e.pc.cd/kZabc123\n" to europe,
        )
        for ((texte, attendu) in attendus) assertEquals(texte, attendu, lireLien(texte))
    }

    @Test
    fun `un lien de depot est refuse avec une explication`() {
        for (texte in listOf(
            "https://e.pcloud.com/#/puplink?code=kZabc123",
            "https://e.pcloud.link/#page=puplink&code=kZabc123",
        )) {
            val erreur = assertThrows(ErreurLien::class.java) { lireLien(texte) }
            assertTrue(erreur.message!!.contains("lien de dépôt"))
            assertFalse(erreur.message!!.contains("kZabc123"))
        }
    }

    @Test
    fun `tout autre texte est refuse`() {
        for (texte in listOf(
            "", "   ", "bonjour", "https://exemple.fr/?code=kZabc123", "https://fauxpcloud.com/?code=kZabc123",
            "http://e.pcloud.link/publink/show?code=kZabc123", "https://e.pcloud.link/publink/show",
            "https://e.pcloud.link/publink/show?code=", "https://e.pcloud.link/publink/show?code=a%26b=c", "https://e.pc.cd/",
        )) assertThrows(texte, ErreurLien::class.java) { lireLien(texte) }
    }
}
