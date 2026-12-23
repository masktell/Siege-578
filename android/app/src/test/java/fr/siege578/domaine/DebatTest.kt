package fr.siege578.domaine

import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.Parole
import fr.siege578.donnees.SEANCE_JSON
import fr.siege578.donnees.Seance
import org.junit.Assert.assertEquals
import org.junit.Test

class DebatTest {
    private val seance = FORMAT.decodeFromString<Seance>(SEANCE_JSON)

    @Test
    fun `les paroles deviennent titres, notes et interventions`() {
        val (presidente, dupont) = seance.orateurs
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
            blocs(seance),
        )
        assertEquals(listOf(3), blocs(seance, 3..3).map { it.place })
        val notes = Seance("S", emptyList(), listOf(Parole("(Les amendements ne sont pas adoptés.)"), Parole("(La séance est levée.)")))
        assertEquals(listOf(false, null), blocs(notes).map { (it as Bloc.Note).adopte })
    }

    @Test
    fun `une place hors de la seance est ignoree`() {
        assertEquals(1 until 4, passage(1, 4, 6))
        for ((debut, fin) in listOf(null to null, 1 to 7, 4 to 4, -1 to 2, 1 to null)) assertEquals(null, passage(debut, fin, 6))
    }

    @Test
    fun `seules les reactions de la salle sont reperees`() {
        val texte = seance.paroles[4].texte
        assertEquals(listOf("(Applaudissements sur les bancs du groupe Alpha)"), reactions(texte).map { texte.substring(it) })
    }
}
