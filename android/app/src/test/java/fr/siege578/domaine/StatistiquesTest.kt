package fr.siege578.domaine

import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import fr.siege578.donnees.scrutinJson
import org.junit.Assert.assertEquals
import org.junit.Test

class StatistiquesTest {
    private fun scrutin(uid: String, vararg groupes: PositionGroupe) =
        FORMAT.decodeFromString<Scrutin>(scrutinJson(uid)).copy(groupes = groupes.toList())

    private val scrutins = listOf(
        scrutin("V2", PositionGroupe("PO1", "pour", 2, 0, 1), PositionGroupe("NI", "pour", 1, 1, 0)),
        scrutin("V1", PositionGroupe("PO1", "contre", 0, 1, 0), PositionGroupe("NI", null, 0, 0, 0)),
        scrutin("V0", PositionGroupe("PO1", "pour", 9, 0, 0)), // sans vote des députés : ne compte pas
    )
    private val details = mapOf(
        "V2" to listOf(
            VoteDepute("PA1", "Ana Un", "PO1", vote = "pour"), VoteDepute("PA2", "Bob Deux", "PO1", vote = "pour"),
            VoteDepute("PA3", "Zoé Trois", "PO1", vote = "abstention"),
            VoteDepute("PA4", "Luc Quatre", "NI", vote = "pour"), VoteDepute("PA5", "Eve Cinq", "NI", vote = "contre"),
        ),
        "V1" to listOf(
            VoteDepute("PA1", "Ana Un", "PO1", vote = "contre"), VoteDepute("PA2", "Bob Deux", "PO1"),
            VoteDepute("PA3", "Zoé Trois", "PO1", cause = "PSE"),
        ),
    )
    private val s = statistiques(scrutins, details, setOf("NI"))

    private fun List<Rang>.lignes() = map { Triple(it.id, it.part.nombre, it.part.total) }

    @Test
    fun `les groupes sont classes, les non-inscrits sans cohesion`() {
        assertEquals(2, s.scrutins)
        // La présidence de séance de PA3 n'est pas un vote manqué.
        assertEquals(listOf(Triple("PO1", 2, 5), Triple("NI", 0, 2)), s.abstentionsGroupes.lignes())
        assertEquals(listOf(Triple("PO1", 3, 4)), s.cohesionGroupes.lignes())
        assertEquals(75, s.cohesionGroupes.single().part.taux)
    }

    @Test
    fun `seuls les deputes concernes sont classes`() {
        assertEquals(listOf(Triple("PA3", 1, 1), Triple("PA2", 1, 2)), s.abstentionsDeputes.lignes())
        assertEquals(listOf(Triple("PA3", 1, 1)), s.differentsDeputes.lignes())
        assertEquals("Zoé Trois", s.abstentionsDeputes.first().nom)
    }

    @Test
    fun `le total d'un depute est toujours le nombre de votes possibles`() {
        val s = statistiques(
            scrutins.take(2),
            mapOf("V2" to listOf(VoteDepute("PA1", "Ana Un", "PO1", vote = "abstention")), "V1" to listOf(VoteDepute("PA1", "Ana Un", "PO1"))),
            emptySet(),
        )
        assertEquals(listOf(Triple("PA1", 2, 2)), s.abstentionsDeputes.lignes())
        assertEquals(listOf(Triple("PA1", 1, 2)), s.differentsDeputes.lignes())
    }

    @Test
    fun `ne pas voter une motion de censure n'est pas une abstention`() {
        val motion = scrutins[0].copy(type = "motion de censure")
        val s = statistiques(listOf(motion), mapOf("V2" to listOf(VoteDepute("PA1", "Ana Un", "PO1"), VoteDepute("PA2", "Bob Deux", "PO1", vote = "pour"))), emptySet())
        assertEquals(emptyList<Rang>(), s.abstentionsDeputes)
        assertEquals(listOf(Triple("PO1", 0, 1)), s.abstentionsGroupes.lignes())
    }

    @Test
    fun `sans donnees, rien n'est classe`() {
        assertEquals(Statistiques(), statistiques(emptyList(), emptyMap(), emptySet()))
    }
}
