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
    fun `les votes d'un depute se partagent en identiques, differents et non-votant`() {
        val avec = votesAvecDepute("PA1", votes, scrutins, details)
        assertEquals(listOf("V1"), avec.communs.map { it.uid })
        assertEquals(listOf("V2"), avec.opposes.map { it.uid })
        assertEquals(listOf("V3"), avec.sansPosition.map { it.uid })
        assertEquals(mapOf("V1" to "pour", "V2" to "contre", "V3" to null), avec.positions)
        assertEquals(Accord("PA1", 1, 2), avec.accord("PA1"))
        assertEquals(null, votesAvecDepute("PA9", votes, scrutins, details).accord("PA9"))
    }

    @Test
    fun `l'annuaire garde le groupe le plus recent, par ordre alphabetique du nom de famille`() {
        val noms = annuaire(scrutins, details)
        assertEquals(listOf("PA2" to "PO1", "PA1" to "PO1"), noms.map { it.id to it.groupe })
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
        assertEquals(emptyList<Scrutin>(), avec.opposes)
        assertEquals(1, avec.nombre(Choix.CONTRE))
        assertEquals(Accord("PA1", 1, 1), avec.accord("PA1"))
    }
}
