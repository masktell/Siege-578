package fr.siege578.donnees

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * `manquants` : fiches demandées, mais absentes du dossier ou illisibles. `details` : votes de députés reçus.
 * `attente` : nombre de votes pas encore dans l'application, par jour (AAAA-MM-JJ).
 */
data class Bilan(val nouveaux: Int, val manquants: Int, val details: Int = 0, val attente: Map<String, Int> = emptyMap())

/** La version 2 ajoute les fiches écrites autour d'un exemple ; celles de la version 1 se lisent toujours. */
private const val VERSION_CONNUE = 2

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
        val aLire = attendus.filter { (loi, s) -> s.fichier !in connus && (s.uid in presents || jour(loi, s) in jours) }
        val lus = mutableMapOf<String, ByteArray>() // un même fichier peut contenir la fiche et le vote des députés
        val nouveaux = aLire.mapNotNull { (loi, s) ->
            val contenu = fichiers[s.fichier]?.let(dossier::telecharger) ?: return@mapNotNull null
            val scrutin = lire<Scrutin>(contenu)?.takeIf { it.uid == s.uid } ?: return@mapNotNull null
            if (s.votes == s.fichier) lus[s.fichier] = contenu
            ScrutinEntite(s.uid, loi.id, loi.titre, scrutin.date, s.fichier, avecCategorie(sansDeputes(contenu.decodeToString()), s.categorie))
        }
        val reclasses = attendus.mapNotNull { (_, s) ->
            val ligne = lignes[s.uid]?.takeIf { it.fichier == s.fichier && s.categorie != null } ?: return@mapNotNull null
            if (ligne.lire().categorie == s.categorie) null else ligne.copy(json = avecCategorie(ligne.json, s.categorie))
        }
        val gardes = presents + nouveaux.map { it.uid }
        val retenus = attendus.filter { (_, s) -> s.uid in gardes }
        // Un complément : s'il manque ou se lit mal, la fiche reste utilisable et la prochaine fois réessaie.
        val detailsConnus = dao.fichiersDetails().toSet()
        val details = retenus.mapNotNull { (_, s) ->
            val nom = s.votes?.takeIf { it !in detailsConnus } ?: return@mapNotNull null
            val contenu = lus[nom] ?: fichiers[nom]?.let(dossier::telecharger) ?: return@mapNotNull null
            val votes = lire<VotesDeputes>(contenu)?.takeIf { it.uid == s.uid } ?: return@mapNotNull null
            DetailEntite(s.uid, nom, FORMAT.encodeToString(votes))
        }
        // Les comptes rendus sont lourds : seule leur place est gardée, et ils se lisent en ligne.
        val debats = retenus.mapNotNull { (_, s) ->
            val nom = s.seance?.takeIf(fichiers::containsKey) ?: return@mapNotNull null
            DebatEntite(s.uid, nom, s.debat?.getOrNull(0), s.debat?.getOrNull(1))
        }
        dao.appliquer(
            nouveaux + reclasses,
            details,
            debats,
            groupes.map { (ref, g) -> GroupeEntite(ref, g.nom, g.sigle, g.couleur) },
            attendus.map { (_, s) -> s.uid }.toSet(),
        )
        val attente = attendus.filter { (_, s) -> s.uid !in gardes }.groupingBy { (loi, s) -> jour(loi, s) }.eachCount()
        Bilan(nouveaux.size, aLire.size - nouveaux.size, details.size, attente)
    }

    /** Compte rendu d'une séance, lu en ligne. */
    suspend fun seance(dossier: Dossier, fichier: String): Seance = withContext(Dispatchers.IO) {
        val fileid = dossier.lister()[fichier] ?: throw ErreurPcloud(DEBAT_ABSENT, Raison.SERVICE)
        lire<Seance>(dossier.telecharger(fileid)) ?: throw ErreurPcloud(DEBAT_ABSENT, Raison.SERVICE)
    }

    /** Le vote des députés est gardé à part : la fiche se relit à chaque changement. */
    private fun sansDeputes(json: String): String {
        val objet = FORMAT.parseToJsonElement(json).jsonObject
        return if ("deputes" in objet) JsonObject(objet - "deputes").toString() else json
    }

    private fun avecCategorie(json: String, code: String?): String =
        if (code == null) json
        else JsonObject(FORMAT.parseToJsonElement(json).jsonObject + ("categorie" to JsonPrimitive(code))).toString()

    /** À défaut de date dans l'index, celle du nom du fichier, puis celle du dernier vote de la loi. */
    private fun jour(loi: LoiIndex, s: ScrutinIndex): String =
        s.date ?: DATE_DU_NOM.find("${s.fichier} ${s.votes} ${s.seance}")?.value ?: loi.dernierVote

    private fun lireIndex(dossier: Dossier, fichiers: Map<String, Long>): Index {
        // L'ordre des noms suit celui du temps.
        val nom = fichiers.keys.filter(NOM_INDEX::matches).maxOrNull()
            ?: throw ErreurPcloud("Ce dossier ne contient pas encore de fiches de vote.", Raison.DOSSIER_VIDE)
        val contenu = dossier.telecharger(fichiers.getValue(nom))
        val version = lire<Version>(contenu)?.version ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
        if (version > VERSION_CONNUE) {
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
        val DATE_DU_NOM = Regex("""\b\d{4}-\d{2}-\d{2}(?=_)""")
        const val DEBAT_ABSENT = "Ce débat est introuvable en ligne pour le moment. Réessayez plus tard."
        const val INCOMPLET = "Le dossier pCloud est incomplet ou abîmé. Réessayez plus tard."
    }
}
