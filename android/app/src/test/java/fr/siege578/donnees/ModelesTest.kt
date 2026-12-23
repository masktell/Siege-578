package fr.siege578.donnees

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelesTest {
    @Test
    fun `un scrutin se lit, position nulle et champ inconnu compris`() {
        val s = FORMAT.decodeFromString<Scrutin>(scrutinJson("VTANR5L17V10446"))
        assertEquals("l'amendement n° 167 de Mme Officielle", s.titreOfficiel)
        assertEquals("Le contexte.", s.fiche.contexteLoi)
        assertEquals(listOf("ALPHA"), s.fiche.argumentsPour.single().groupes)
        assertEquals(76, s.resultat.pour)
        assertEquals("pour", s.groupes[0].position)
        assertNull(s.groupes[2].position)
    }

    @Test
    fun `une fiche ecrite autour d'un exemple se lit`() {
        val f = FORMAT.decodeFromString<Scrutin>(scrutinExempleJson("VTANR5L17V10446")).fiche
        assertEquals("Imaginez un **village isolé**.", f.situation)
        assertEquals("Le délai passe à ==10 ans==.", f.siPour)
        assertEquals("Du temps en plus", f.argumentsPour.single().accroche)
        assertEquals("", f.quoi)
    }

    @Test
    fun `l'index et les groupes se lisent`() {
        val index = FORMAT.decodeFromString<Index>(INDEX_JSON)
        assertEquals("VTANR5L17V10446-a1b2c3d4e5f6.json", index.lois[0].scrutins.single().fichier)
        assertEquals("BETA", FORMAT.decodeFromString<Map<String, GroupeInfo>>(GROUPES_JSON).getValue("PO2").sigle)
    }

    @Test
    fun `un choix se retrouve par son code`() {
        assertEquals(Choix.ABSTENTION, Choix.deCode("abstention"))
        assertNull(Choix.deCode("oui"))
    }
}
