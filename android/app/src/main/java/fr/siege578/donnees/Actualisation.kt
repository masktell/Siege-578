package fr.siege578.donnees

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * `manquants` : pages demandées, mais absentes du dossier ou illisibles.
 * `attente` : nombre de votes pas encore dans l'application, par jour (AAAA-MM-JJ).
 * `sansCreditsDepuis` : voir [Index.sansCreditsDepuis].
 */
data class Bilan(
    val nouveaux: Int, val manquants: Int, val attente: Map<String, Int> = emptyMap(), val sansCreditsDepuis: String? = null,
)

/** Version des fichiers que l'application sait lire. */
private const val VERSION = 3

/** Recopie dans la base ce que le dossier a de nouveau. Rien n'est écrit avant que tout soit téléchargé. */
class Actualisation(private val dao: VotesDao) {
    @Serializable
    private data class Version(val version: Int)

    /** Seuls les votes des `jours` demandés entrent dans l'application ; ceux qui y sont déjà sont toujours tenus à jour. */
    suspend fun lancer(dossier: Dossier, jours: Set<String>): Bilan = withContext(Dispatchers.IO) {
        val fichiers = dossier.lister()
        val index = lireIndex(dossier, fichiers)
        val groupes = fichiers[index.groupes]?.let { lire<Map<String, GroupeInfo>>(dossier.telecharger(it)) }
            ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
        val connus = dao.fichiers().toSet()
        val attendus = index.lois.flatMap { loi -> loi.scrutins.map { loi to it } }
        val lignes = dao.lignes().associateBy { it.uid }
        val presents = lignes.keys
        val aLire = attendus.filter { (_, s) -> s.fichier !in connus && (s.uid in presents || s.date in jours) }
        val votes = mutableListOf<DetailEntite>()
        val nouveaux = aLire.mapNotNull { (loi, s) ->
            val contenu = fichiers[s.fichier]?.let(dossier::telecharger) ?: return@mapNotNull null
            val scrutin = lire<Scrutin>(contenu)?.takeIf { it.uid == s.uid } ?: return@mapNotNull null
            lire<VotesDeputes>(contenu)?.let { votes += DetailEntite(s.uid, s.fichier, FORMAT.encodeToString(it)) }
            ScrutinEntite(s.uid, loi.id, loi.titre, scrutin.date, s.fichier, avecCategorie(sansDeputes(contenu.decodeToString()), s.categorie))
        }
        val reclasses = attendus.mapNotNull { (_, s) ->
            val ligne = lignes[s.uid]?.takeIf { it.fichier == s.fichier && s.categorie != null } ?: return@mapNotNull null
            if (ligne.lire().categorie == s.categorie) null else ligne.copy(json = avecCategorie(ligne.json, s.categorie))
        }
        val gardes = presents + nouveaux.map { it.uid }
        dao.appliquer(
            nouveaux + reclasses,
            votes,
            groupes.map { (ref, g) -> GroupeEntite(ref, g.nom, g.sigle, g.couleur, g.suite, g.disparu) },
            attendus.map { (_, s) -> s.uid }.toSet(),
        )
        val attente = attendus.filter { (_, s) -> s.uid !in gardes }.groupingBy { (_, s) -> s.date }.eachCount()
        Bilan(nouveaux.size, aLire.size - nouveaux.size, attente, index.sansCreditsDepuis)
    }

    /** Votes à signaler, par jour : même règle que `EtatApp.joursNouveaux`. Rien n'est écrit dans la base. */
    suspend fun attente(dossier: Dossier): Map<String, Int> = withContext(Dispatchers.IO) {
        val presents = dao.uids().toSet()
        val dernier = dao.dernierJour().orEmpty()
        lireIndex(dossier, dossier.lister()).lois.flatMap { it.scrutins }
            .filter { it.uid !in presents && it.date >= dernier }.groupingBy { it.date }.eachCount()
    }

    /** Texte complet d'une loi, lu en ligne. */
    suspend fun texte(dossier: Dossier, fichier: String): TexteLoi = lireEnLigne(dossier, fichier)

    /** Débats d'une réunion ou d'une séance, lus en ligne. */
    suspend fun debat(dossier: Dossier, fichier: String): Transcription = lireEnLigne(dossier, fichier)

    private suspend inline fun <reified T> lireEnLigne(dossier: Dossier, fichier: String): T = withContext(Dispatchers.IO) {
        dossier.lister()[fichier]?.let { lire<T>(dossier.telecharger(it)) } ?: throw ErreurPcloud(ABSENT, Raison.SERVICE)
    }

    /** Le vote des députés est gardé à part : la fiche se relit à chaque changement. */
    private fun sansDeputes(json: String): String {
        val objet = FORMAT.parseToJsonElement(json).jsonObject
        return if ("deputes" in objet) JsonObject(objet - "deputes").toString() else json
    }

    private fun avecCategorie(json: String, code: String?): String =
        if (code == null) json
        else JsonObject(FORMAT.parseToJsonElement(json).jsonObject + ("categorie" to JsonPrimitive(code))).toString()

    private fun lireIndex(dossier: Dossier, fichiers: Map<String, Long>): Index {
        // L'ordre des noms suit celui du temps.
        val nom = fichiers.keys.filter(NOM_INDEX::matches).maxOrNull()
            ?: throw ErreurPcloud(VIDE, Raison.DOSSIER_VIDE)
        val contenu = dossier.telecharger(fichiers.getValue(nom))
        val version = lire<Version>(contenu)?.version ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
        if (version < VERSION) throw ErreurPcloud(VIDE, Raison.DOSSIER_VIDE)
        if (version > VERSION) {
            throw ErreurPcloud("Ces fiches demandent une version plus récente de l’application.", Raison.VERSION)
        }
        return lire<Index>(contenu) ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
    }

    private inline fun <reified T> lire(contenu: ByteArray): T? = try {
        FORMAT.decodeFromString<T>(contenu.decodeToString())
    } catch (_: IllegalArgumentException) { // dont SerializationException
        null
    }

    private companion object {
        const val VIDE = "Ce dossier ne contient pas encore de lois."
        const val ABSENT = "Ce document est introuvable en ligne pour le moment. Réessayez plus tard."
        const val INCOMPLET = "Le dossier pCloud est incomplet ou abîmé. Réessayez plus tard."
    }
}
