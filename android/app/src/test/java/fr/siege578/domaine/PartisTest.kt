package fr.siege578.domaine

import fr.siege578.donnees.Choix
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import fr.siege578.donnees.scrutinJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PartisTest {
    private val ancien = GroupeEntite("A", "Ancien nom", "AN", "#111111", suite = "B")
    private val nouveau = GroupeEntite("B", "Nouveau nom", "NN", "#222222")
    private val autre = GroupeEntite("C", "Autre", "C", "#333333")
    private val partis = Partis(listOf(ancien, nouveau, autre))

    private fun scrutin(uid: String, vararg refs: String) = FORMAT.decodeFromString<Scrutin>(scrutinJson(uid))
        .copy(groupes = refs.map { PositionGroupe(it, "pour", 10, 0, 0) })

    @Test
    fun `les votes d'avant et d'apres un changement de nom sont reunis`() {
        val scrutins = listOf(scrutin("V1", "A", "C"), scrutin("V2", "B", "C")).map(partis::actuel)
        val accords = calculerAccords(mapOf("V1" to Choix.POUR, "V2" to Choix.CONTRE), scrutins)
        assertEquals(listOf(Accord("B", 1, 2), Accord("C", 1, 2)), accords)
    }

    @Test
    fun `un ancien identifiant mene au nom actuel`() {
        assertEquals(listOf("Nouveau nom", "Nouveau nom", "Autre"), listOf("A", "B", "C").map { partis.groupes.getValue(it).nom })
        assertEquals(listOf("B", "C", null), partis.actuels(listOf("A", "C", null).map { VoteDepute("PA1", groupe = it) }).map { it.groupe })
    }

    @Test
    fun `sans changement de nom rien ne bouge`() {
        val s = scrutin("V1", "B", "C")
        assertSame(s, partis.actuel(s))
        val orphelin = ancien.copy(suite = "absent")
        assertEquals("Ancien nom", Partis(listOf(orphelin)).groupes.getValue("A").nom)
    }
}
