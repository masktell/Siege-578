package fr.siege578.domaine

import fr.siege578.donnees.Choix
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import java.text.Normalizer

/** `siege` : sa place au vote le plus récent ; nul s'il ne siège plus. */
data class Depute(val id: String, val nom: String, val groupe: String?, val siege: Int? = null)

/** Vote de chaque député, par scrutin. */
typealias Details = Map<String, List<VoteDepute>>

fun votesAvecDepute(id: String, votes: Map<String, Choix>, scrutins: List<Scrutin>, details: Details): VotesAvec =
    comparer(votes, scrutins) { s -> details[s.uid]?.find { it.id == id }?.let { Position(choixDuDepute(it)) } }

/** Chaque député nommé, avec son groupe le plus récent, trié par nom de famille. */
fun annuaire(scrutins: List<Scrutin>, details: Details): List<Depute> {
    val connus = LinkedHashMap<String, Depute>()
    val recents = scrutins.sortedByDescending { it.date }
    // Chaque vote liste tous les députés en fonction : une place plus ancienne peut avoir changé d'occupant.
    val places = recents.firstNotNullOfOrNull { s -> details[s.uid]?.ifEmpty { null } }.orEmpty().associate { it.id to it.siege }
    for (s in recents) for (d in details[s.uid].orEmpty()) {
        if (d.nom != null) connus.getOrPut(d.id) { Depute(d.id, d.nom, d.groupe, places[d.id]) }
    }
    return connus.values.sortedBy { normaliser(it.nom.substringAfter(' ')) }
}

private val ACCENTS = Regex("\\p{Mn}+")

private fun normaliser(texte: String) = ACCENTS.replace(Normalizer.normalize(texte, Normalizer.Form.NFD), "").lowercase()

/** Vrai si chaque mot saisi figure dans le titre de la loi ou dans la date de son vote, JJ/MM/AA. */
fun correspond(scrutin: Scrutin, titreLoi: String, date: String, saisie: String): Boolean =
    correspond("${scrutin.fiche.titreSimple} $titreLoi $date", saisie)

/** Vrai si chaque mot saisi figure dans le texte. */
fun correspond(texte: String, saisie: String): Boolean {
    val cible = normaliser(texte)
    return normaliser(saisie).split(' ').all { it in cible }
}
