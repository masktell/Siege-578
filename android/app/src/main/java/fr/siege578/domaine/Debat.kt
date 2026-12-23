package fr.siege578.domaine

import fr.siege578.donnees.Orateur
import fr.siege578.donnees.Seance

/** Séance où un scrutin a été voté, avec la place de son débat, nulle si elle n'est pas connue. */
data class Debat(val seance: Seance, val passage: IntRange?)

/** Morceau du compte rendu. `place` : sa première parole dans la séance. */
sealed interface Bloc {
    val place: Int

    data class Titre(override val place: Int, val texte: String, val niveau: Int) : Bloc

    /** « (Il est procédé au scrutin.) ». `adopte` : ce qu'elle annonce, nul si elle n'annonce pas un vote. */
    data class Note(override val place: Int, val texte: String, val adopte: Boolean?) : Bloc

    data class Intervention(override val place: Int, val orateur: Orateur, val paragraphes: List<String>) : Bloc
}

/** Place du débat, ou nul si elle sort de la séance. */
fun passage(debut: Int?, fin: Int?, taille: Int): IntRange? =
    if (debut != null && fin != null && debut in 0 until fin && fin <= taille) debut until fin else null

/** Les paroles qui se suivent d'un même orateur forment une seule intervention. */
fun blocs(seance: Seance, places: IntRange = seance.paroles.indices): List<Bloc> {
    val resultat = mutableListOf<Bloc>()
    for (place in places) {
        val parole = seance.paroles[place]
        val texte = lisible(parole.texte)
        if (texte.isBlank()) continue
        val orateur = parole.orateur?.let(seance.orateurs::getOrNull)
        val dernier = resultat.lastOrNull()
        when {
            parole.titre != null -> resultat += Bloc.Titre(place, texte, parole.titre)
            orateur == null -> resultat += Bloc.Note(place, texte.removeSurrounding("(", ")"), adoption(texte))
            dernier is Bloc.Intervention && dernier.orateur == orateur ->
                resultat[resultat.lastIndex] = dernier.copy(paragraphes = dernier.paragraphes + texte)
            else -> resultat += Bloc.Intervention(place, orateur, listOf(texte))
        }
    }
    return resultat
}

private val REJET = Regex("(?:n.(?:est|a|ont)|ne sont) pas (?:été )?adopté")
private val ADOPTION = Regex("(?:est|sont|a été|ont été) adopté")

private fun adoption(texte: String): Boolean? = when {
    REJET.containsMatchIn(texte) -> false
    ADOPTION.containsMatchIn(texte) -> true
    else -> null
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
