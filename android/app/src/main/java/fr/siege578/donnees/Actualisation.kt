package fr.siege578.donnees

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** `manquants` : fiches annoncées par l'index, mais absentes du dossier ou illisibles. `details` : votes de députés et séances reçus. */
data class Bilan(val nouveaux: Int, val manquants: Int, val details: Int = 0)

private const val VERSION_CONNUE = 1

/** Recopie dans la base ce que le dossier a de nouveau. Rien n'est écrit avant que tout soit téléchargé. */
class Actualisation(private val dao: VotesDao) {
    @Serializable
    private data class Version(val version: Int)

    suspend fun lancer(dossier: Dossier): Bilan = withContext(Dispatchers.IO) {
        val fichiers = dossier.lister()
        val index = lireIndex(dossier, fichiers)
        val groupes = fichiers[index.groupes]?.let { lire<Map<String, GroupeInfo>>(dossier.telecharger(it)) }
            ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
        val connus = dao.fichiers().toSet()
        val attendus = index.lois.flatMap { loi -> loi.scrutins.map { loi to it } }
        val aLire = attendus.filter { (_, s) -> s.fichier !in connus }
        val nouveaux = aLire.mapNotNull { (loi, s) ->
            val contenu = fichiers[s.fichier]?.let(dossier::telecharger) ?: return@mapNotNull null
            val scrutin = lire<Scrutin>(contenu)?.takeIf { it.uid == s.uid } ?: return@mapNotNull null
            ScrutinEntite(s.uid, loi.id, loi.titre, scrutin.date, s.fichier, contenu.decodeToString())
        }
        // Un complément : s'il manque ou se lit mal, la fiche reste utilisable et la prochaine fois réessaie.
        val detailsConnus = dao.fichiersDetails().toSet()
        val details = attendus.mapNotNull { (_, s) ->
            val nom = s.votes?.takeIf { it !in detailsConnus } ?: return@mapNotNull null
            val contenu = fichiers[nom]?.let(dossier::telecharger) ?: return@mapNotNull null
            lire<VotesDeputes>(contenu)?.takeIf { it.uid == s.uid } ?: return@mapNotNull null
            DetailEntite(s.uid, nom, contenu.decodeToString())
        }
        val seancesConnues = dao.fichiersSeances().toSet()
        val avecSeance = attendus.mapNotNull { (_, s) -> s.seance?.let { nom -> nom to s } }
        val seances = avecSeance.map { it.first }.distinct().filter { it !in seancesConnues }.mapNotNull { nom ->
            val contenu = fichiers[nom]?.let(dossier::telecharger) ?: return@mapNotNull null
            lire<Seance>(contenu)?.let { SeanceEntite(nom, contenu.decodeToString()) }
        }
        val lisibles = seancesConnues + seances.map { it.fichier }
        val debats = avecSeance.filter { (nom, _) -> nom in lisibles }
            .map { (nom, s) -> DebatEntite(s.uid, nom, s.debat?.getOrNull(0), s.debat?.getOrNull(1)) }
        dao.appliquer(
            nouveaux,
            details,
            seances,
            debats,
            groupes.map { (ref, g) -> GroupeEntite(ref, g.nom, g.sigle, g.couleur) },
            attendus.map { (_, s) -> s.uid }.toSet(),
        )
        Bilan(nouveaux.size, aLire.size - nouveaux.size, details.size + seances.size)
    }

    /** Contrôle un lien sans rien enregistrer : le dossier répond et contient un index lisible. */
    suspend fun verifier(dossier: Dossier) {
        withContext(Dispatchers.IO) { lireIndex(dossier, dossier.lister()) }
    }

    private fun lireIndex(dossier: Dossier, fichiers: Map<String, Long>): Index {
        // L'ordre des noms suit celui du temps.
        val nom = fichiers.keys.filter(NOM_INDEX::matches).maxOrNull()
            ?: throw ErreurPcloud("Ce dossier ne contient pas encore de fiches de vote.", Raison.DOSSIER_VIDE)
        val contenu = dossier.telecharger(fichiers.getValue(nom))
        val version = lire<Version>(contenu)?.version ?: throw ErreurPcloud(INCOMPLET, Raison.SERVICE)
        if (version != VERSION_CONNUE) {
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
        const val INCOMPLET = "Le dossier pCloud est incomplet ou abîmé. Réessayez plus tard."
    }
}
