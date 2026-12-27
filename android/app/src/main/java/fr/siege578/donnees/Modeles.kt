package fr.siege578.donnees

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Format des fichiers du préparateur, décrit dans le README. */
val FORMAT = Json { ignoreUnknownKeys = true }

enum class Choix(val code: String, val libelle: String) {
    POUR("pour", "Pour"),
    CONTRE("contre", "Contre"),
    ABSTENTION("abstention", "Abstention");

    companion object {
        fun deCode(code: String?): Choix? = entries.find { it.code == code }
    }
}

/** Domaine d'un vote. L'ordre est celui de l'affichage et des couleurs. */
enum class Categorie(val code: String, val libelle: String) {
    SANTE("sante", "Santé"),
    ECONOMIE("economie", "Économie et travail"),
    LOGEMENT("logement", "Logement et transports"),
    FAMILLE("famille", "Famille et solidarité"),
    ENVIRONNEMENT("environnement", "Environnement et agriculture"),
    ECOLE("ecole", "École et culture"),
    JUSTICE("justice", "Justice et sécurité"),
    ETAT("etat", "État et international"),
    AUTRE("", "Non classé");

    companion object {
        fun deCode(code: String?): Categorie = entries.find { it.code == code } ?: AUTRE
    }
}

@Serializable
data class Index(
    val version: Int,
    @SerialName("genere_le") val genereLe: String,
    val groupes: String,
    val lois: List<LoiIndex>,
    val alerte: AlerteRobot? = null,
) {
    /** L'alerte à montrer ; nulle si tout va bien, ou si cette version ne la connaît pas. */
    val alerteConnue: AlerteRobot? get() = alerte?.takeIf { it.type in AlerteRobot.CONNUES }
}

/** Ce qui empêche le robot de préparer les nouvelles lois. `depuis` : AAAA-MM-JJ. */
@Serializable
data class AlerteRobot(val type: String, val depuis: String) {
    companion object {
        /** Plus de crédits chez Claude, jusqu'à la recharge. */
        const val CREDITS = "credits"
        /** Limite de dépenses du mois atteinte, jusqu'au mois suivant. */
        const val PLAFOND = "plafond"
        /** Limite de dépenses du jour atteinte, jusqu'au lendemain. */
        const val PLAFOND_JOUR = "plafond_jour"
        val CONNUES = setOf(CREDITS, PLAFOND, PLAFOND_JOUR)
    }
}

@Serializable
data class LoiIndex(
    val id: String,
    val titre: String,
    @SerialName("dernier_vote") val dernierVote: String,
    val scrutins: List<ScrutinIndex>,
)

/** `categorie` : code de [Categorie]. */
@Serializable
data class ScrutinIndex(val uid: String, val fichier: String, val date: String, val categorie: String? = null)

/** `suite` : le groupe actuel qui continue celui-ci, après un changement de nom. `disparu` : rien ne le continue. */
@Serializable
data class GroupeInfo(val nom: String, val sigle: String, val couleur: String, val suite: String? = null, val disparu: Boolean = false)

/** Le vote final d'une loi, et la page qui l'explique. `texte` et `debats` nomment des fichiers lus en ligne. */
@Serializable
data class Scrutin(
    val uid: String,
    val date: String,
    val type: String,
    @SerialName("titre_officiel") val titreOfficiel: String,
    val loi: Loi,
    val fiche: Fiche,
    @SerialName("a_verifier") val aVerifier: Boolean,
    /** Code de [Categorie], recopié de l'index à l'importation. */
    val categorie: String? = null,
    val texte: String,
    val debats: List<LienDebat>,
    val resultat: Resultat,
    val groupes: List<PositionGroupe>,
)

@Serializable
data class Loi(val id: String, val titre: String)

@Serializable
data class LienDebat(val titre: String, val date: String, val fichier: String)

/** Dans les textes, « **…** » marque le gras et « ==…== » un chiffre. Un texte vide n'est pas affiché. */
@Serializable
data class Fiche(
    @SerialName("titre_simple") val titreSimple: String,
    val resume: String,
    val contexte: String,
    @SerialName("en_chiffres") val enChiffres: String,
    val aujourdhui: String,
    @SerialName("si_pour") val siPour: String,
    @SerialName("si_contre") val siContre: String,
    val articles: List<ArticleCle>,
    val modifications: List<Modification>,
    val questions: List<Question>,
)

@Serializable
data class ArticleCle(val accroche: String, val texte: String)

/** Changement demandé pendant les débats. `sort` : « acceptée », « refusée », « retirée » ou « sans objet ». */
@Serializable
data class Modification(val accroche: String, val texte: String, val sort: String, val raison: String, val auteurs: List<Auteur>)

/** `groupe` : sigle, vide pour qui n'en a pas. */
@Serializable
data class Auteur(val nom: String, val groupe: String)

/** Point discuté : ce que répond chaque camp. */
@Serializable
data class Question(val question: String, val oui: Reponse, val non: Reponse)

@Serializable
data class Reponse(val texte: String, val groupes: List<String>)

@Serializable
data class Resultat(val sort: String, val votants: Int, val pour: Int, val contre: Int, val abstentions: Int)

@Serializable
data class PositionGroupe(
    @SerialName("organe_ref") val organeRef: String,
    val position: String?,
    val pour: Int,
    val contre: Int,
    val abstentions: Int,
) {
    /** Choix du groupe : à égalité avec l'abstention, le pour ou le contre l'emporte. Nul si personne n'a voté, ou s'il y a autant de pour que de contre. */
    val choix: String? get() = position ?: when {
        pour > contre && pour >= abstentions -> "pour"
        contre > pour && contre >= abstentions -> "contre"
        else -> null
    }
}

@Serializable
data class VotesDeputes(val uid: String, val deputes: List<VoteDepute>)

/**
 * Sans `vote`, le député n'a pas voté. L'Assemblée ne publie pas les présences dans l'hémicycle.
 * `cause` : il présidait l'Assemblée ou la séance, et ne pouvait donc pas voter.
 */
@Serializable
data class VoteDepute(
    val id: String,
    val nom: String? = null,
    val groupe: String? = null,
    val siege: Int? = null,
    val vote: String? = null,
    val delegation: Boolean = false,
    val cause: String? = null,
)

/** Texte complet d'une loi. */
@Serializable
data class TexteLoi(val uid: String, val titre: String, val blocs: List<BlocLoi>)

/** `t` : « division », « article », « mention » ou « alinea ». */
@Serializable
data class BlocLoi(val t: String, val x: String)

/** Débats d'une réunion ou d'une séance. Chaque parole renvoie à la place de son orateur dans la liste. `video` : adresse de la séance filmée. */
@Serializable
data class Transcription(
    val titre: String, val date: String, val orateurs: List<Orateur>, val paroles: List<Parole>, val video: String? = null,
)

/** Sans `groupe` : le gouvernement, ou qui préside la séance. */
@Serializable
data class Orateur(val nom: String, val id: String? = null, val groupe: String? = null)

/** `titre` : niveau du titre. Ni titre ni orateur : une note du compte rendu. `debut` : seconde de la vidéo. */
@Serializable
data class Parole(val texte: String, val orateur: Int? = null, val titre: Int? = null, val debut: Int? = null)
