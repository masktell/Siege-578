package fr.siege578.domaine

import fr.siege578.donnees.Orateur
import fr.siege578.donnees.Transcription

/** Morceau du compte rendu. `place` : sa première parole dans le débat. */
sealed interface Bloc {
    val place: Int

    data class Titre(override val place: Int, val texte: String, val niveau: Int) : Bloc

    /** « (Il est procédé au scrutin.) ». `adopte` : ce qu'elle annonce, nul si elle n'annonce pas un vote. */
    data class Note(override val place: Int, val texte: String, val adopte: Boolean?) : Bloc

    /** `debut` : seconde de la vidéo où elle commence. */
    data class Intervention(
        override val place: Int, val orateur: Orateur, val paragraphes: List<String>, val debut: Int? = null,
    ) : Bloc
}

/** Les paroles qui se suivent d'un même orateur forment une seule intervention. */
fun blocs(debat: Transcription): List<Bloc> {
    val resultat = mutableListOf<Bloc>()
    for ((place, parole) in debat.paroles.withIndex()) {
        val texte = lisible(parole.texte)
        if (texte.isBlank()) continue
        val orateur = parole.orateur?.let(debat.orateurs::getOrNull)
        val dernier = resultat.lastOrNull()
        when {
            parole.titre != null -> resultat += Bloc.Titre(place, texte, parole.titre)
            orateur == null -> resultat += Bloc.Note(place, texte.removeSurrounding("(", ")"), adoption(texte))
            dernier is Bloc.Intervention && dernier.orateur == orateur ->
                resultat[resultat.lastIndex] = dernier.copy(paragraphes = dernier.paragraphes + texte)
            else -> resultat += Bloc.Intervention(place, orateur, listOf(texte), parole.debut)
        }
    }
    return resultat
}

/** « 5:07 » ou « 1:05:07 ». */
fun duree(secondes: Int): String {
    val (h, m, s) = Triple(secondes / 3600, secondes / 60 % 60, secondes % 60)
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private val REJET = Regex("(?:n.(?:est|a|ont)|ne sont) pas (?:été )?adopté|\\bn.adopte(?:nt)? pas|\\brejette(?:nt)?\\b|(?:est|sont|a été|ont été) rejeté")
private val ADOPTION = Regex("(?:est|sont|a été|ont été) (?:ainsi )?adopté|(?<!\\bn.)\\badopte(?:nt)?\\b")

/** Une note qui annonce à la fois un rejet et une adoption n'a pas de couleur. */
private fun adoption(texte: String): Boolean? {
    val rejet = REJET.containsMatchIn(texte)
    return if (rejet == ADOPTION.containsMatchIn(texte)) null else !rejet
}

private val NUMERO = Regex("\\bnos?(?= \\d)")
private val LIGNE_RESULTAT = Regex(" (?=Nombre de (?:votants|suffrages)|Majorité (?:absolue|requise)|Pour l.adoption|Contre \\d)")

/** « no 61 » devient « n° 61 », et chaque chiffre d'un résultat a sa ligne. */
private fun lisible(texte: String): String {
    val numerote = NUMERO.replace(texte.trim(), "n°")
    return if ("Nombre de votants" in numerote) LIGNE_RESULTAT.replace(numerote, "\n") else numerote
}

private val REACTION = Regex(
    "\\((?=[^)]*(?:Applaudissement|Exclamation|Rire|Sourire|Protestation|Murmure|Mouvement|Huée|Brouhaha|applaudi|lève|exclame|rit |rient|proteste|s.asso))[^)]*\\)",
)

/** Réactions de la salle, entre parenthèses dans le texte d'un orateur. */
fun reactions(texte: String): List<IntRange> = REACTION.findAll(texte).map { it.range }.toList()
