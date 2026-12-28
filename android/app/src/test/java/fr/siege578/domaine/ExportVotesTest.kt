package fr.siege578.domaine

import fr.siege578.donnees.VoteEntite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportVotesTest {
    private val votes = listOf(
        VoteEntite("VTANR5L17V10446", "pour", "2026-12-23"),
        VoteEntite("VTANR5L17V10331", "abstention", "2026-12-24", favori = true),
    )

    @Test
    fun `un export se reimporte a l'identique`() {
        val texte = exporter(votes)
        assertTrue("siege578-votes" in texte)
        assertEquals(votes, importer(texte))
        assertEquals(emptyList<VoteEntite>(), importer(exporter(emptyList())))
    }

    @Test
    fun `un export d'avant les favoris se lit encore`() {
        val ancien = """{"format": "siege578-votes", "version": 1, "votes": [{"scrutin": "V1", "choix": "pour", "date": "2026-12-23"}]}"""
        assertEquals(listOf(VoteEntite("V1", "pour", "2026-12-23")), importer(ancien))
    }

    @Test
    fun `un fichier etranger ou abime est refuse en bloc`() {
        val bon = exporter(votes)
        for (texte in listOf(
            "", "bonjour", "[]", "{}", bon.dropLast(5),
            bon.replace("siege578-votes", "autre"),
            bon.replace("\"version\": 1", "\"version\": 2"),
            bon.replace("abstention", "peut-être"),
            bon.replace("VTANR5L17V10331", "../x"),
            bon.replace("2026-12-24", "hier"),
            bon.replace("VTANR5L17V10331", "VTANR5L17V10446"),
        )) assertThrows(texte, ErreurImport::class.java) { importer(texte) }
    }
}
