package fr.siege578.domaine

import fr.siege578.donnees.DEBAT_JSON
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.Parole
import fr.siege578.donnees.Transcription
import org.junit.Assert.assertEquals
import org.junit.Test

class DebatTest {
    private val debat = FORMAT.decodeFromString<Transcription>(DEBAT_JSON)

    @Test
    fun `les paroles deviennent titres, notes et interventions`() {
        val (presidente, dupont) = debat.orateurs
        assertEquals(
            listOf(
                Bloc.Titre(0, "Article 1er", 2),
                Bloc.Intervention(1, presidente, listOf(
                    "Je mets aux voix l’amendement n° 12.",
                    "Voici le résultat du scrutin :\nNombre de votants 135\nPour l’adoption 47\nContre 88",
                )),
                Bloc.Note(3, "L’amendement n° 12 n’est pas adopté.", false),
                Bloc.Intervention(4, dupont, listOf("Merci (Applaudissements sur les bancs du groupe Alpha) à tous (vraiment).")),
                Bloc.Note(5, "Les amendements n° 13 et 14 sont adoptés.", true),
            ),
            blocs(debat),
        )
        val notes = mapOf(
            "(Les amendements ne sont pas adoptés.)" to false, "(La séance est levée.)" to null,
            "La commission rejette l’amendement." to false, "Suivant l’avis de la rapporteure, la commission adopte l’amendement." to true,
            "La commission n’adopte pas l’amendement." to false, "L’amendement AS1 est retiré." to null,
            "La commission rejette l’amendement AS1 et adopte l’amendement AS2." to null,
        )
        val lues = blocs(Transcription("", "", emptyList(), notes.keys.map { Parole(it) }))
        assertEquals(notes.values.toList(), lues.map { (it as Bloc.Note).adopte })
    }

    @Test
    fun `seules les reactions de la salle sont reperees`() {
        val texte = debat.paroles[4].texte
        assertEquals(listOf("(Applaudissements sur les bancs du groupe Alpha)"), reactions(texte).map { texte.substring(it) })
    }
}
