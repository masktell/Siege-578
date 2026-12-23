package fr.siege578.domaine

import fr.siege578.donnees.Categorie
import fr.siege578.donnees.Choix
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import kotlin.math.roundToInt

/** Proximité avec un groupe : `accords` votes identiques sur `communs` votes où les deux ont une position. */
data class Accord(val organeRef: String, val accords: Int, val communs: Int) {
    val taux: Int get() = (100.0 * accords / communs).roundToInt()
}

data class AccordCategorie(val categorie: Categorie, val identiques: Int, val differents: Int)

/** Tous les scrutins qui concernent le groupe ou le député, face aux votes de l'utilisateur. L'ordre reçu est gardé. */
data class VotesAvec(
    val communs: List<Scrutin>,
    val opposes: List<Scrutin>,
    /** Rien à comparer : égalité dans le groupe, député qui présidait, ou non-vote à une motion de censure. */
    val sansPosition: List<Scrutin>,
    /** L'utilisateur n'y a pas encore voté : le choix du groupe ou du député ne doit pas lui être montré. */
    val aVoter: List<Scrutin>,
    /** Choix du groupe ou du député pour chaque scrutin ci-dessus, nul s'il n'en a pas. */
    val positions: Map<String, String?>,
) {
    fun accord(id: String): Accord? =
        (communs.size + opposes.size).takeIf { it > 0 }?.let { Accord(id, communs.size, it) }

    /** Votes identiques et différents dans chaque catégorie où il y en a, dans l'ordre des catégories. */
    fun parCategorie(): List<AccordCategorie> = (communs + opposes).groupBy { Categorie.deCode(it.categorie) }.toSortedMap()
        .map { (categorie, votes) -> votes.count { it in communs }.let { AccordCategorie(categorie, it, votes.size - it) } }

    fun nombre(choix: Choix?): Int = positions.values.count { it == choix?.code }
}

/** Dans les statistiques, ne pas voter compte comme une abstention. */
private fun Scrutin.nonVote(): String? = if (seulsLesPour) null else Choix.ABSTENTION.code

/** Choix du groupe pour les statistiques ; nul en cas d'égalité. */
internal fun Scrutin.choixDuGroupe(g: PositionGroupe): String? =
    if (g.pour + g.contre + g.abstentions == 0) g.position ?: nonVote() else g.position

/** Choix du député pour les statistiques ; nul s'il présidait et ne pouvait donc pas voter. */
internal fun Scrutin.choixDuDepute(d: VoteDepute): String? = d.vote ?: if (d.cause == null) nonVote() else null

fun votesAvec(organeRef: String, votes: Map<String, Choix>, scrutins: List<Scrutin>): VotesAvec {
    return comparer(votes, scrutins) { s -> s.groupes.find { it.organeRef == organeRef }?.let { Position(s.choixDuGroupe(it)) } }
}

/** `choix` nul : pas de position, ou pas voté. */
internal class Position(val choix: String?)

/** `position` rend nul quand le groupe ou le député n'est pas concerné par le scrutin. */
internal fun comparer(votes: Map<String, Choix>, scrutins: List<Scrutin>, position: (Scrutin) -> Position?): VotesAvec {
    val concernes = scrutins.mapNotNull { s -> position(s)?.let { s to it.choix } }
    val (faits, aVoter) = concernes.partition { (s, _) -> s.uid in votes }
    val (sans, avec) = faits.partition { (_, choix) -> choix == null }
    val (communs, opposes) = avec.partition { (s, choix) -> choix == votes.getValue(s.uid).code }
    return VotesAvec(
        communs.map { it.first }, opposes.map { it.first }, sans.map { it.first }, aVoter.map { it.first },
        concernes.associate { (s, choix) -> s.uid to choix },
    )
}

/** Du groupe le plus proche au plus éloigné. Une abstention ou un non-vote des deux côtés est un accord. */
fun calculerAccords(votes: Map<String, Choix>, scrutins: List<Scrutin>): List<Accord> =
    scrutins
        .flatMap { s ->
            val choix = votes[s.uid] ?: return@flatMap emptyList()
            s.groupes.mapNotNull { g -> s.choixDuGroupe(g)?.let { g.organeRef to (it == choix.code) } }
        }
        .groupBy({ it.first }, { it.second })
        .map { (ref, resultats) -> Accord(ref, resultats.count { it }, resultats.size) }
        .sortedWith(
            compareByDescending<Accord> { it.accords.toDouble() / it.communs }
                .thenByDescending { it.communs }
                .thenBy { it.organeRef },
        )

/** Dans une catégorie : combien de fois l'utilisateur y a voté, et les groupes du plus proche au plus éloigné. */
data class AccordsCategorie(val categorie: Categorie, val votes: Int, val accords: List<Accord>)

/** Seules les catégories où l'utilisateur a voté, dans leur ordre d'affichage. */
fun accordsParCategorie(votes: Map<String, Choix>, scrutins: List<Scrutin>): List<AccordsCategorie> =
    scrutins.filter { it.uid in votes }.groupBy { Categorie.deCode(it.categorie) }.toSortedMap()
        .map { (categorie, faits) -> AccordsCategorie(categorie, faits.size, calculerAccords(votes, faits)) }
