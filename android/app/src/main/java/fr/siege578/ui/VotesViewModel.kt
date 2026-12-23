package fr.siege578.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.siege578.domaine.Accord
import fr.siege578.domaine.Debat
import fr.siege578.domaine.Depute
import fr.siege578.domaine.Details
import fr.siege578.domaine.ErreurImport
import fr.siege578.domaine.Statistiques
import fr.siege578.domaine.annuaire
import fr.siege578.domaine.calculerAccords
import fr.siege578.domaine.exporter
import fr.siege578.domaine.importer
import fr.siege578.domaine.passage
import fr.siege578.domaine.statistiques
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Choix
import fr.siege578.donnees.ClientPcloud
import fr.siege578.donnees.Dossier
import fr.siege578.donnees.ErreurLien
import fr.siege578.donnees.ErreurPcloud
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.LienPcloud
import fr.siege578.donnees.Reglages
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import fr.siege578.donnees.VoteEntite
import fr.siege578.donnees.VotesDao
import fr.siege578.donnees.lireLien
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LoiVotes(val id: String, val titre: String, val scrutins: List<Scrutin>)

data class Message(val texte: String, val erreur: Boolean)

data class EtatApp(
    /** Faux tant que la base n'a pas été lue une première fois. */
    val charge: Boolean = false,
    val lienPresent: Boolean = false,
    val enCours: Boolean = false,
    val message: Message? = null,
    val lois: List<LoiVotes> = emptyList(),
    val votes: Map<String, Choix> = emptyMap(),
    val groupes: Map<String, GroupeEntite> = emptyMap(),
    val accords: List<Accord> = emptyList(),
    /** Votes des députés, y compris pour les scrutins où l'utilisateur n'a pas encore voté. */
    val deputes: Details = emptyMap(),
    val annuaire: List<Depute> = emptyList(),
    /** Scrutins dont le compte rendu est sur le téléphone. */
    val debats: Set<String> = emptySet(),
    val statistiques: Statistiques = Statistiques(),
) {
    /** Du vote le plus récent au plus ancien, toutes lois mêlées. */
    val scrutins: List<Scrutin> by lazy {
        lois.flatMap { it.scrutins }.sortedWith(compareByDescending<Scrutin> { it.date }.thenByDescending { it.uid })
    }

    /** Groupes présents dans au moins un scrutin. */
    val partis: List<GroupeEntite> by lazy {
        scrutins.flatMap { s -> s.groupes.map { it.organeRef } }.distinct().mapNotNull(groupes::get).sortedBy { it.nom }
    }

    fun scrutin(uid: String): Pair<LoiVotes, Scrutin>? =
        lois.firstNotNullOfOrNull { loi -> loi.scrutins.find { it.uid == uid }?.let { loi to it } }
}

class VotesViewModel(
    private val dao: VotesDao,
    private val reglages: Reglages,
    private val actualisation: Actualisation,
    private val ouvrirDossier: (LienPcloud) -> Dossier = { ClientPcloud(it) },
) : ViewModel() {
    private data class Activite(val lienPresent: Boolean, val enCours: Boolean = false, val message: Message? = null)

    private val activite = MutableStateFlow(Activite(reglages.lien != null))

    /** Fichiers déjà lus : chaque vote de l'utilisateur ferait sinon tout relire. */
    private val lus = ConcurrentHashMap<String, List<VoteDepute>>()

    private val contenu = combine(
        dao.scrutins(), dao.votes(), dao.groupes(), dao.details(), dao.debats(),
    ) { lignes, votesLus, groupes, details, debats ->
        val lus = lignes.map { it to it.lire() }
        val votes = votesLus.mapNotNull { v -> Choix.deCode(v.choix)?.let { v.scrutinUid to it } }.toMap()
        val deputes = details.associate { d -> d.uid to this.lus.getOrPut(d.fichier) { d.lire().deputes } }
        val nonInscrits = groupes.filter { it.sigle == "NI" }.map { it.organeRef }.toSet()
        EtatApp(
            charge = true,
            // Les lignes vont du vote le plus récent au plus ancien : les lois suivent leur dernier vote.
            lois = lus.groupBy({ it.first.loiId }, { it }).map { (id, votesLoi) ->
                LoiVotes(id, votesLoi.first().first.loiTitre, votesLoi.map { it.second })
            },
            votes = votes,
            groupes = groupes.associateBy { it.organeRef },
            accords = calculerAccords(votes, lus.map { it.second }),
            deputes = deputes,
            annuaire = annuaire(lus.map { it.second }, deputes),
            debats = debats.map { it.uid }.toSet(),
            statistiques = statistiques(lus.map { it.second }, deputes, nonInscrits),
        )
    }.flowOn(Dispatchers.Default)

    val etat: StateFlow<EtatApp> = combine(contenu, activite) { c, a ->
        c.copy(lienPresent = a.lienPresent, enCours = a.enCours, message = a.message)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, EtatApp(lienPresent = reglages.lien != null))

    val lien: String get() = reglages.lien.orEmpty()

    init {
        if (reglages.lien != null) actualiser(discret = true)
    }

    /** `discret` : à l'ouverture, rien n'est dit si tout va bien. */
    fun actualiser(discret: Boolean = false) = occuper {
        val enregistre = reglages.lien ?: return@occuper null
        val bilan = actualisation.lancer(ouvrirDossier(lireLien(enregistre)))
        when {
            bilan.manquants > 0 -> Message("${bilan.manquants} fiche(s) n’ont pas pu être lues. Réessayez plus tard.", true)
            discret && bilan.nouveaux == 0 -> null
            bilan.nouveaux == 0 && bilan.details > 0 -> Message("Votes des députés et débats mis à jour.", false)
            bilan.nouveaux == 0 -> Message("Tout est à jour.", false)
            else -> Message("${bilan.nouveaux} fiche(s) ajoutée(s) ou mise(s) à jour.", false)
        }
    }

    /** Le lien n'est enregistré que s'il mène à un dossier de fiches. */
    fun enregistrerLien(texte: String) = occuper {
        val dossier = ouvrirDossier(lireLien(texte))
        actualisation.verifier(dossier)
        reglages.lien = texte.trim()
        activite.update { it.copy(lienPresent = true) }
        val bilan = actualisation.lancer(dossier)
        Message("Lien enregistré. ${bilan.nouveaux} fiche(s) ajoutée(s) ou mise(s) à jour.", false)
    }

    fun voter(uid: String, choix: Choix) {
        viewModelScope.launch { dao.voter(VoteEntite(uid, choix.code, LocalDate.now().toString())) }
    }

    /** Le scrutin redevient « à voter ». */
    fun annulerVote(uid: String) {
        viewModelScope.launch {
            dao.annulerVote(uid)
            annoncer("Vote annulé : ce texte est de nouveau à voter.", false)
        }
    }

    /** Nul si le compte rendu n'est pas sur le téléphone. */
    suspend fun debat(uid: String): Debat? = withContext(Dispatchers.Default) {
        val place = dao.debat(uid) ?: return@withContext null
        val seance = dao.seance(place.fichier)?.lire() ?: return@withContext null
        Debat(seance, passage(place.debut, place.fin, seance.paroles.size))
    }

    suspend fun exporterVotes(): String = exporter(dao.votes().first())

    fun importerVotes(texte: String) = occuper {
        val votes = importer(texte)
        dao.importer(votes)
        Message("${votes.size} vote(s) importé(s).", false)
    }

    fun annoncer(texte: String, erreur: Boolean) = activite.update { it.copy(message = Message(texte, erreur)) }

    fun effacerMessage() = activite.update { it.copy(message = null) }

    /** Une seule tâche à la fois ; toute erreur devient un message. */
    private fun occuper(tache: suspend () -> Message?) {
        if (activite.value.enCours) return
        activite.update { it.copy(enCours = true, message = null) }
        viewModelScope.launch {
            val message = try {
                tache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val connue = e is ErreurPcloud || e is ErreurLien || e is ErreurImport
                Message(e.message.takeIf { connue } ?: "Une erreur inattendue est survenue. Réessayez.", true)
            }
            activite.update { it.copy(enCours = false, message = message) }
        }
    }
}
