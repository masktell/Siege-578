package fr.siege578.domaine

import fr.siege578.donnees.Choix
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import java.text.Normalizer

data class Depute(val id: String, val nom: String, val groupe: String?)

/** Vote de chaque député, par scrutin. */
typealias Details = Map<String, List<VoteDepute>>

fun votesAvecDepute(id: String, votes: Map<String, Choix>, scrutins: List<Scrutin>, details: Details): VotesAvec =
    comparer(votes, scrutins) { s -> details[s.uid]?.find { it.id == id }?.let { Position(s.choixDuDepute(it)) } }

/** Chaque député nommé, avec son groupe le plus récent, trié par nom de famille. */
fun annuaire(scrutins: List<Scrutin>, details: Details): List<Depute> {
    val connus = LinkedHashMap<String, Depute>()
    for (s in scrutins.sortedByDescending { it.date }) for (d in details[s.uid].orEmpty()) {
        if (d.nom != null) connus.getOrPut(d.id) { Depute(d.id, d.nom, d.groupe) }
    }
    return connus.values.sortedBy { normaliser(it.nom.substringAfter(' ')) }
}

private val ACCENTS = Regex("\\p{Mn}+")

private fun normaliser(texte: String) = ACCENTS.replace(Normalizer.normalize(texte, Normalizer.Form.NFD), "").lowercase()

/** Vrai si chaque mot saisi figure dans le texte. */
fun correspond(texte: String, saisie: String): Boolean {
    val cible = normaliser(texte)
    return normaliser(saisie).split(' ').all { it in cible }
}
