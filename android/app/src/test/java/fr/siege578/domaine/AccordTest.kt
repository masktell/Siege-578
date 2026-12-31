package fr.siege578.domaine

import fr.siege578.donnees.Categorie
import fr.siege578.donnees.Choix
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.scrutinJson
import org.junit.Assert.assertEquals
import org.junit.Test

class AccordTest {
    private fun scrutin(uid: String, vararg positions: Pair<String, String?>) =
        FORMAT.decodeFromString<Scrutin>(scrutinJson(uid))
            .copy(groupes = positions.map { (ref, p) -> PositionGroupe(ref, p, if (p == null) 1 else 0, if (p == null) 1 else 0, 0) })

    @Test
    fun `accords comptes par groupe sur les seuls pour et contre, du plus proche au plus eloigne`() {
        val scrutins = listOf(
            scrutin("V1", "A" to "pour", "B" to "contre", "C" to null),
            scrutin("V2", "A" to "contre", "B" to "abstention", "C" to "abstention"),
            scrutin("V3", "A" to "pour", "B" to "contre", "C" to null),
            scrutin("V4", "A" to "pour", "D" to "pour"),
        )
        val votes = mapOf("V1" to Choix.POUR, "V2" to Choix.ABSTENTION, "V3" to Choix.POUR, "V9" to Choix.POUR)
        assertEquals(listOf(Accord("A", 2, 2), Accord("B", 0, 2), Accord("C", 0, 2)), calculerAccords(votes, scrutins))
        assertEquals(67, Accord("A", 2, 3).taux)
    }

    @Test
    fun `a taux egal, le plus de votes communs d'abord`() {
        val scrutins = listOf(scrutin("V1", "A" to "pour", "B" to "pour"), scrutin("V2", "B" to "pour"))
        val votes = mapOf("V1" to Choix.POUR, "V2" to Choix.POUR)
        assertEquals(listOf("B", "A"), calculerAccords(votes, scrutins).map { it.organeRef })
    }

    @Test
    fun `les votes avec un groupe se partagent en communs et opposes, une egalite etant un choix different`() {
        val scrutins = listOf(
            scrutin("V1", "A" to "pour"), scrutin("V2", "A" to "contre"), scrutin("V3", "A" to null),
            scrutin("V4", "B" to "pour"), scrutin("V5", "A" to "pour"), scrutin("V6", "A" to "pour"),
        )
        val votes = listOf("V1", "V2", "V3", "V4", "V5").associateWith { Choix.POUR }
        val avec = votesAvec("A", votes, scrutins)
        assertEquals(listOf("V1", "V5"), avec.communs.map { it.uid })
        assertEquals(listOf("V2", "V3"), avec.opposes.map { it.uid })
        assertEquals(emptyList<Scrutin>(), avec.sansPosition)
        assertEquals(0, avec.nombre(Choix.ABSTENTION))
        assertEquals(5, avec.total)
    }

    @Test
    fun `sans vote, aucun accord`() = assertEquals(emptyList<Accord>(), calculerAccords(emptyMap(), listOf(scrutin("V1", "A" to "pour"))))

    @Test
    fun `chaque categorie classe les groupes sur ses seuls votes`() {
        val scrutins = listOf(
            scrutin("V1", "A" to "pour", "B" to "contre").copy(categorie = "logement"),
            scrutin("V2", "A" to "contre", "B" to "pour").copy(categorie = "sante"),
            scrutin("V3", "A" to "contre", "B" to "pour").copy(categorie = "ecole"),
        )
        assertEquals(
            listOf(
                AccordsCategorie(Categorie.SANTE, 1, listOf(Accord("B", 1, 1), Accord("A", 0, 1))),
                AccordsCategorie(Categorie.LOGEMENT, 1, listOf(Accord("A", 1, 1), Accord("B", 0, 1))),
            ),
            accordsParCategorie(mapOf("V1" to Choix.POUR, "V2" to Choix.POUR), scrutins),
        )
    }

    @Test
    fun `un groupe dont personne n'a vote compte comme une abstention, meme a une motion de censure`() {
        val absent = listOf(PositionGroupe("A", null, 0, 0, 0))
        val scrutins = listOf(
            scrutin("V1").copy(groupes = absent), scrutin("V2").copy(groupes = absent),
            scrutin("V3").copy(groupes = absent, type = "motion de censure"),
        )
        val votes = mapOf("V1" to Choix.ABSTENTION, "V2" to Choix.POUR, "V3" to Choix.CONTRE)
        assertEquals(listOf(Accord("A", 0, 2)), calculerAccords(votes, scrutins))
        assertEquals(3, votesAvec("A", votes, scrutins).nombre(Choix.ABSTENTION))
    }

    @Test
    fun `les abstentions de l'utilisateur restent hors du calcul`() {
        val scrutins = listOf(
            scrutin("V1", "A" to "abstention").copy(categorie = "sante"), scrutin("V2", "A" to "pour").copy(categorie = "sante"),
            scrutin("V3", "A" to "abstention").copy(categorie = "logement"),
        )
        val votes = mapOf("V1" to Choix.ABSTENTION, "V2" to Choix.POUR, "V3" to Choix.ABSTENTION)
        val avec = votesAvec("A", votes, scrutins)
        assertEquals(listOf("V1", "V3"), avec.abstentions.map { it.uid })
        assertEquals(Accord("A", 1, 1), avec.accord("A"))
        assertEquals(listOf(AccordCategorie(Categorie.SANTE, 1, 0)), avec.parCategorie())
        assertEquals(listOf(AccordsCategorie(Categorie.SANTE, 1, listOf(Accord("A", 1, 1)))), accordsParCategorie(votes, scrutins))
        assertEquals(emptyList<Accord>(), calculerAccords(votes - "V2", scrutins))
        assertEquals(null, votesAvec("A", votes - "V2", scrutins).accord("A"))
    }

    @Test
    fun `a egalite avec l'abstention, le pour ou le contre l'emporte`() {
        fun choix(pour: Int, contre: Int, abstentions: Int) = choixDuGroupe(PositionGroupe("A", null, pour, contre, abstentions))
        assertEquals("pour", choix(2, 0, 2))
        assertEquals("contre", choix(1, 5, 5))
        for ((pour, contre, abstentions) in listOf(Triple(1, 1, 0), Triple(5, 5, 5))) assertEquals(EGALITE, choix(pour, contre, abstentions))
        assertEquals("abstention", choix(0, 0, 0))
        assertEquals("abstention", choix(1, 1, 5))
    }
}
