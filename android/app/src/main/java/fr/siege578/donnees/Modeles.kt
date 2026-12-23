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
)

@Serializable
data class LoiIndex(
    val id: String,
    val titre: String,
    @SerialName("dernier_vote") val dernierVote: String,
    val scrutins: List<ScrutinIndex>,
)

/**
 * `votes` : fichier du vote de chaque député, le même que `fichier` s'il contient les deux. `seance` : fichier du compte rendu, partagé par les scrutins du même jour.
 * `debat` : place du débat de ce scrutin dans la séance, fin exclue. Chacun est absent tant qu'il n'a pas été déposé.
 * `date` : jour du vote, absent des anciens index. `categorie` : code de [Categorie].
 */
@Serializable
data class ScrutinIndex(
    val uid: String,
    val fichier: String,
    val date: String? = null,
    val categorie: String? = null,
    val votes: String? = null,
    val seance: String? = null,
    val debat: List<Int>? = null,
)

@Serializable
data class GroupeInfo(val nom: String, val sigle: String, val couleur: String)

@Serializable
data class Scrutin(
    val uid: String,
    val date: String,
    val type: String,
    @SerialName("titre_officiel") val titreOfficiel: String,
    val loi: Loi,
    val fiche: Fiche,
    @SerialName("debat_trouve") val debatTrouve: Boolean,
    @SerialName("a_verifier") val aVerifier: Boolean,
    /** Pourquoi ce vote a été choisi ; vide si ce n'est pas dit. */
    val raison: String = "",
    /** Code de [Categorie], recopié de l'index à l'importation. */
    val categorie: String? = null,
    val resultat: Resultat,
    val groupes: List<PositionGroupe>,
)

@Serializable
data class Loi(val id: String, val titre: String)

/**
 * `situation` à `enChiffres` : la fiche écrite autour d'un exemple, où « **…** » marque le gras et « ==…== » un chiffre.
 * `quoi`, `pourquoi` et `contexteLoi` : les fiches des index de version 1. Un texte vide n'est pas affiché.
 */
@Serializable
data class Fiche(
    @SerialName("titre_simple") val titreSimple: String,
    val situation: String = "",
    val contexte: String = "",
    val aujourdhui: String = "",
    @SerialName("si_pour") val siPour: String = "",
    @SerialName("si_contre") val siContre: String = "",
    @SerialName("en_chiffres") val enChiffres: String = "",
    val quoi: String = "",
    val pourquoi: String = "",
    @SerialName("contexte_loi") val contexteLoi: String = "",
    @SerialName("arguments_pour") val argumentsPour: List<Argument>,
    @SerialName("arguments_contre_fond") val argumentsContreFond: List<Argument>,
    @SerialName("arguments_contre_insuffisant") val argumentsContreInsuffisant: List<Argument>,
)

@Serializable
data class Argument(val texte: String, val groupes: List<String>, val accroche: String = "")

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

/** Compte rendu d'une séance. Chaque parole renvoie à la place de son orateur dans la liste. */
@Serializable
data class Seance(val seance: String, val orateurs: List<Orateur>, val paroles: List<Parole>)

/** Sans `groupe` : le gouvernement, ou qui préside la séance. */
@Serializable
data class Orateur(val nom: String, val id: String? = null, val groupe: String? = null)

/** `titre` : niveau du titre. Ni titre ni orateur : une note du compte rendu. */
@Serializable
data class Parole(val texte: String, val orateur: Int? = null, val titre: Int? = null)
