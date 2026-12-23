package fr.siege578.donnees

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Réponses par URL ; une URL sans réponse est une panne réseau. */
class FauxHttp(private val reponses: Map<String, String>) : Http {
    val appels = mutableListOf<String>()

    override fun lire(url: String): ByteArray {
        appels += url
        return reponses[url]?.toByteArray() ?: throw IOException("panne sur $url")
    }
}

class ClientPcloudTest {
    private val code = "kZsecret"
    private val lien = LienPcloud(HOTE_EUROPE, code)
    private val listeEurope = "https://eapi.pcloud.com/showpublink?code=$code"
    private val listeUs = "https://api.pcloud.com/showpublink?code=$code"

    private fun fichier(nom: String, id: Int) = """{"isfolder": false, "name": "$nom", "fileid": $id}"""

    private fun dossier(vararg contenu: String) =
        """{"result": 0, "metadata": {"isfolder": true, "contents": [${contenu.joinToString()}]}}"""

    private fun erreur(vararg reponses: Pair<String, String>): ErreurPcloud =
        assertThrows(ErreurPcloud::class.java) { ClientPcloud(lien, FauxHttp(mapOf(*reponses))).lister() }
            .also { assertFalse(it.toString().contains(code)) }

    @Test
    fun `les fichiers aux noms exacts sont gardes, sous-dossiers d'envoi compris`() {
        val http = FauxHttp(mapOf(listeEurope to dossier(
            fichier("index-20261223T080000Z.json", 1),
            fichier("index-20261223T080000Z (2).json", 2),
            fichier("essai-20261223T080000Z.json", 3),
            fichier("groupes-3f2a9c1d7e40.json", 4),
            fichier("2026-12-03_votes-VTANR5L17V10331-b14aee896f39.json", 10),
            fichier("2026-12-03_seance-RUANR5L17S2027IDS31103-f7521a031fd7.json", 11),
            fichier("VTANR5L17V10446-a1b2c3d4e5f6.json", 5),
            fichier("VTANR5L17V10446-a1b2c3d4e5f6.json.bak", 6),
            fichier("2026-12-15_interdire-de-deroger_VTANR5L17V10446-a1b2c3d4e5f6.json", 8),
            fichier("2026-12-15_interdire (2)_VTANR5L17V10446-a1b2c3d4e5f6.json", 9),
            """{"isfolder": true, "name": "Files from Preparateur on Dec 23, 2026 (1)", "folderid": 9, "contents": [${fichier("groupes-000000000000.json", 7)}]}""",
        )))
        assertEquals(
            mapOf("index-20261223T080000Z.json" to 1L, "groupes-3f2a9c1d7e40.json" to 4L, "groupes-000000000000.json" to 7L,
                "2026-12-03_votes-VTANR5L17V10331-b14aee896f39.json" to 10L,
                "2026-12-03_seance-RUANR5L17S2027IDS31103-f7521a031fd7.json" to 11L,
                "VTANR5L17V10446-a1b2c3d4e5f6.json" to 5L,
                "2026-12-15_interdire-de-deroger_VTANR5L17V10446-a1b2c3d4e5f6.json" to 8L),
            ClientPcloud(lien, http).lister(),
        )
    }

    @Test
    fun `un code inconnu est essaye dans l'autre region, gardee ensuite`() {
        val http = FauxHttp(mapOf(
            listeEurope to """{"result": 7001, "error": "Invalid link 'code'."}""",
            listeUs to dossier(fichier("groupes-3f2a9c1d7e40.json", 4)),
            "https://api.pcloud.com/getpublinkdownload?code=$code&fileid=4" to """{"result": 0, "path": "/a/b.json", "hosts": ["c1.pcloud.com"]}""",
            "https://c1.pcloud.com/a/b.json" to "contenu",
        ))
        val client = ClientPcloud(lien, http)
        assertEquals(1, client.lister().size)
        assertEquals("contenu", client.telecharger(4).decodeToString())
    }

    @Test
    fun `le deuxieme serveur sert si le premier est en panne`() {
        val http = FauxHttp(mapOf(
            "https://eapi.pcloud.com/getpublinkdownload?code=$code&fileid=4" to
                """{"result": 0, "path": "/x%20y.json", "hosts": ["p1.pcloud.com", "p2.pcloud.com"]}""",
            "https://p2.pcloud.com/x%20y.json" to "ok",
        ))
        assertEquals("ok", ClientPcloud(lien, http).telecharger(4).decodeToString())
    }

    @Test
    fun `un serveur etranger a pcloud est refuse`() {
        val http = FauxHttp(mapOf(
            "https://eapi.pcloud.com/getpublinkdownload?code=$code&fileid=4" to """{"result": 0, "path": "/x", "hosts": ["mechant.fr"]}""",
            "https://mechant.fr/x" to "piège",
        ))
        assertThrows(ErreurPcloud::class.java) { ClientPcloud(lien, http).telecharger(4) }
        assertFalse(http.appels.any { "mechant" in it })
    }

    @Test
    fun `chaque refus a sa raison`() {
        fun code(n: Int) = """{"result": $n, "error": "x $code"}"""
        assertEquals(Raison.LIEN, erreur(listeEurope to code(7001), listeUs to code(2012)).raison)
        erreur(listeEurope to code(7002)).let { assertEquals(Raison.LIEN, it.raison); assertTrue("supprimé" in it.message!!) }
        erreur(listeEurope to code(7004)).let { assertEquals(Raison.LIEN, it.raison); assertTrue("expiré" in it.message!!) }
        assertEquals(Raison.SERVICE, erreur(listeEurope to code(7005)).raison)
        assertEquals(Raison.SERVICE, erreur(listeEurope to code(7006)).raison)
        assertEquals(Raison.SERVICE, erreur(listeEurope to "<html>").raison)
        assertEquals(Raison.RESEAU, erreur().raison)
        assertEquals(Raison.LIEN, erreur(listeEurope to """{"result": 0, "metadata": {"isfolder": false, "name": "a.json"}}""").raison)
    }
}
