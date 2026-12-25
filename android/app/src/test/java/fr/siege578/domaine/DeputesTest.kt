package fr.siege578.domaine

import fr.siege578.donnees.Choix
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import fr.siege578.donnees.scrutinJson
import org.junit.Assert.assertEquals
import org.junit.Test

class DeputesTest {
    private val scrutins = listOf("V4", "V3", "V2", "V1").map { FORMAT.decodeFromString<Scrutin>(scrutinJson(it)) }
    private val votes = listOf("V1", "V2", "V3").associateWith { Choix.POUR }
    private val details = mapOf(
        "V1" to listOf(VoteDepute("PA1", "Ana Élan", "ANCIEN", 1, "pour"), VoteDepute("PA2", "Bob", "PO1", 2)),
        "V2" to listOf(VoteDepute("PA1", "Ana Élan", "PO1", 1, "contre"), VoteDepute("PA2", "Bob", "PO1", 2, "pour")),
        "V3" to listOf(VoteDepute("PA1", "Ana Élan", "PO1", 1), VoteDepute("PA3", siege = 3, vote = "abstention")),
    )

    @Test
    fun `les votes d'un depute se partagent en identiques et differents, un non-vote valant abstention`() {
        val avec = votesAvecDepute("PA1", votes, scrutins, details)
        assertEquals(listOf("V1"), avec.communs.map { it.uid })
        assertEquals(listOf("V3", "V2"), avec.opposes.map { it.uid })
        assertEquals(mapOf("V1" to "pour", "V2" to "contre", "V3" to "abstention"), avec.positions)
        assertEquals(Accord("PA1", 1, 3), avec.accord("PA1"))
        val preside = mapOf("V1" to listOf(VoteDepute("PA1", cause = "PSE")))
        assertEquals(listOf("V1"), votesAvecDepute("PA1", votes, scrutins, preside).sansPosition.map { it.uid })
        assertEquals(null, votesAvecDepute("PA9", votes, scrutins, details).accord("PA9"))
    }

    @Test
    fun `une abstention de l'utilisateur ne se compare a aucun depute`() {
        val avec = votesAvecDepute("PA1", votes + ("V3" to Choix.ABSTENTION), scrutins, details)
        assertEquals(listOf("V3"), avec.abstentions.map { it.uid })
        assertEquals(Accord("PA1", 1, 2), avec.accord("PA1"))
    }

    @Test
    fun `l'annuaire garde le groupe le plus recent, par ordre alphabetique du nom de famille`() {
        val noms = annuaire(scrutins, details)
        assertEquals(listOf("PA2" to "PO1", "PA1" to "PO1"), noms.map { it.id to it.groupe })
    }

    @Test
    fun `l'annuaire donne la place au dernier vote, et aucune a qui ne siege plus`() {
        val demenage = details + ("V4" to listOf(VoteDepute("PA1", "Ana Élan", "PO1", 2)))
        assertEquals(mapOf("PA1" to 2, "PA2" to null), annuaire(scrutins, demenage).associate { it.id to it.siege })
    }

    @Test
    fun `la recherche ignore accents, majuscules et ordre des mots`() {
        for (saisie in listOf("elan", "ÉLAN ana", " Ana É")) assertEquals(true, correspond("Ana Élan", saisie))
        assertEquals(false, correspond("Ana Élan", "bob"))
    }

    @Test
    fun `un scrutin pas encore vote compte, mais reste a part`() {
        val avec = votesAvecDepute("PA1", votes - "V2", scrutins, details)
        assertEquals(listOf("V2"), avec.aVoter.map { it.uid })
        assertEquals(listOf("V3"), avec.opposes.map { it.uid })
        assertEquals(1, avec.nombre(Choix.CONTRE))
        assertEquals(Accord("PA1", 1, 2), avec.accord("PA1"))
    }
}
