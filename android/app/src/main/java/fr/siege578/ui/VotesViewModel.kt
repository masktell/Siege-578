package fr.siege578.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.siege578.domaine.Accord
import fr.siege578.domaine.Depute
import fr.siege578.domaine.Details
import fr.siege578.domaine.ErreurImport
import fr.siege578.domaine.Partis
import fr.siege578.domaine.Statistiques
import fr.siege578.domaine.annuaire
import fr.siege578.domaine.calculerAccords
import fr.siege578.domaine.exporter
import fr.siege578.domaine.importer
import fr.siege578.domaine.statistiques
import fr.siege578.donnees.AlerteRobot
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Categorie
import fr.siege578.donnees.Choix
import fr.siege578.donnees.ClientPcloud
import fr.siege578.donnees.Direct
import fr.siege578.donnees.DirectAssemblee
import fr.siege578.donnees.Dossier
import fr.siege578.donnees.ErreurLien
import fr.siege578.donnees.ErreurPcloud
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.LIEN_LECTURE
import fr.siege578.donnees.LienPcloud
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.TexteLoi
import fr.siege578.donnees.Transcription
import fr.siege578.donnees.VoteDepute
import fr.siege578.donnees.VoteEntite
import fr.siege578.donnees.VotesDao
import fr.siege578.donnees.lireLien
import java.io.IOException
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

/** Rangées comme à l'écran : par catégorie, de la plus récente à la plus ancienne dans chacune. */
fun parCategorie(scrutins: List<Scrutin>): Map<Categorie, List<Scrutin>> = scrutins.groupBy { Categorie.deCode(it.categorie) }.toSortedMap()

data class EtatApp(
    /** Faux tant que la base n'a pas été lue une première fois. */
    val charge: Boolean = false,
    val enCours: Boolean = false,
    val message: Message? = null,
    /** Votes pas encore importés, par jour (AAAA-MM-JJ) ; nul tant que le dossier n'a pas été consulté. */
    val attente: Map<String, Int>? = null,
    /** Ce qui empêche le robot de préparer les nouvelles lois ; nul si tout va bien. */
    val alerte: AlerteRobot? = null,
    val lois: List<LoiVotes> = emptyList(),
    val votes: Map<String, Choix> = emptyMap(),
    /** Parmi les lois votées. */
    val favoris: Set<String> = emptySet(),
    val groupes: Map<String, GroupeEntite> = emptyMap(),
    val accords: List<Accord> = emptyList(),
    /** Votes des députés, y compris pour les scrutins où l'utilisateur n'a pas encore voté. */
    val deputes: Details = emptyMap(),
    val annuaire: List<Depute> = emptyList(),
    val statistiques: Statistiques = Statistiques(),
    /** Choisi dans les paramètres. */
    val disparusVisibles: Boolean = false,
) {
    /** Partis disparus présents dans au moins un scrutin. */
    val disparus: Set<String> by lazy {
        scrutins.flatMap { s -> s.groupes.map { it.organeRef } }.filter { groupes[it]?.disparu == true }.toSet()
    }

    /** Absents des listes et des classements ; le détail d'un vote et les pages ouvertes depuis lui les montrent toujours. */
    val caches: Set<String> get() = if (disparusVisibles) emptySet() else disparus

    /** Du vote le plus récent au plus ancien, toutes lois mêlées. */
    val scrutins: List<Scrutin> by lazy {
        lois.flatMap { it.scrutins }.sortedWith(compareByDescending<Scrutin> { it.date }.thenByDescending { it.uid })
    }

    /**
     * Votes à signaler : ceux qui manquent depuis le jour le plus récent déjà importé. Les plus anciens restent
     * dans le calendrier, sans être comptés. Tant que rien n'est importé, tous comptent.
     */
    val nouveaux: Int by lazy { attente.orEmpty().filterKeys { it in joursNouveaux }.values.sum() }

    val joursNouveaux: Set<String> by lazy {
        val dernier = scrutins.firstOrNull()?.date.orEmpty() // les dates AAAA-MM-JJ se comparent comme du texte
        attente.orEmpty().keys.filter { it >= dernier }.toSet()
    }

    val aVoter: List<Scrutin> by lazy { scrutins.filter { it.uid !in votes } }

    /** La loi à voter qui suit celle-ci dans la liste, puis en reprenant du début ; nul s'il n'en reste aucune autre. */
    fun suivante(uid: String): String? {
        val ordre = parCategorie(scrutins).values.flatten().map { it.uid }
        val place = ordre.indexOf(uid)
        return (ordre.drop(place + 1) + ordre.take(place.coerceAtLeast(0))).firstOrNull { it !in votes }
    }

    /** Groupes à montrer, présents dans au moins un scrutin. */
    val partis: List<GroupeEntite> by lazy {
        scrutins.flatMap { s -> s.groupes.map { it.organeRef } }.distinct().filter { it !in caches }.mapNotNull(groupes::get).sortedBy { it.nom }
    }

    fun scrutin(uid: String): Pair<LoiVotes, Scrutin>? =
        lois.firstNotNullOfOrNull { loi -> loi.scrutins.find { it.uid == uid }?.let { loi to it } }
}

/** Où en est la lecture en ligne d'un document. */
sealed interface Lecture<out T> {
    data object EnCours : Lecture<Nothing>
    data class Pret<T>(val contenu: T) : Lecture<T>
    data class Echec(val raison: String) : Lecture<Nothing>
}

private const val DOCUMENTS_GARDES = 6
private const val UNE_HEURE = 3_600_000L

class VotesViewModel(
    private val dao: VotesDao,
    private val actualisation: Actualisation,
    private val ouvrirDossier: (LienPcloud) -> Dossier = { ClientPcloud(it) },
    private val assemblee: DirectAssemblee = DirectAssemblee(),
    disparusVisibles: Boolean = false,
    private val retenirDisparus: (Boolean) -> Unit = {},
    /** Reçoit les votes pas encore importés, par jour, à chaque consultation du dossier. */
    private val retenirAttente: (Map<String, Int>) -> Unit = {},
) : ViewModel() {
    private val disparusVisibles = MutableStateFlow(disparusVisibles)

    private data class Activite(
        val enCours: Boolean = false, val message: Message? = null, val attente: Map<String, Int>? = null,
        val alerte: AlerteRobot? = null,
    )

    private val activite = MutableStateFlow(Activite())

    /** Heure de la dernière recherche. */
    private var cherche = 0L

    /** Fichiers déjà lus : chaque vote de l'utilisateur ferait sinon tout relire. */
    private val lus = ConcurrentHashMap<String, List<VoteDepute>>()

    /** Derniers documents lus en ligne : y revenir ne retélécharge rien. */
    private val documents = ConcurrentHashMap<String, Any>()

    private val contenu = combine(dao.scrutins(), dao.votes(), dao.groupes(), dao.details()) { lignes, votesLus, groupes, details ->
        val partis = Partis(groupes)
        val lus = lignes.map { it to partis.actuel(it.lire()) }
        val votes = votesLus.mapNotNull { v -> Choix.deCode(v.choix)?.let { v.scrutinUid to it } }.toMap()
        val deputes = details.associate { d -> d.uid to partis.actuels(this.lus.getOrPut(d.fichier) { d.lire().deputes }) }
        val nonInscrits = groupes.filter { it.sigle == "NI" }.map { it.organeRef }.toSet()
        EtatApp(
            charge = true,
            // Les lignes vont du vote le plus récent au plus ancien : les lois suivent leur dernier vote.
            lois = lus.groupBy({ it.first.loiId }, { it }).map { (id, votesLoi) ->
                LoiVotes(id, votesLoi.first().first.loiTitre, votesLoi.map { it.second })
            },
            votes = votes,
            favoris = votesLus.filter { it.favori }.map { it.scrutinUid }.toSet(),
            groupes = partis.groupes,
            accords = calculerAccords(votes, lus.map { it.second }),
            deputes = deputes,
            annuaire = annuaire(lus.map { it.second }, deputes),
            statistiques = statistiques(lus.map { it.second }, deputes, nonInscrits),
        )
    }.flowOn(Dispatchers.Default)

    val etat: StateFlow<EtatApp> = combine(contenu, activite, this.disparusVisibles) { c, a, visibles ->
        c.copy(enCours = a.enCours, message = a.message, attente = a.attente, alerte = a.alerte, disparusVisibles = visibles)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, EtatApp())

    init {
        chercher()
    }

    /** Compte les votes à importer et met à jour ceux qui sont déjà là. Rien d'autre n'entre dans l'application. */
    fun chercher() = occuper {
        cherche = System.currentTimeMillis()
        consulter(emptySet())
    }

    /** Au retour dans l'application : une recherche vieille d'une heure est refaite. */
    fun rafraichir() {
        if (System.currentTimeMillis() - cherche > UNE_HEURE) chercher()
    }

    /** Importe les votes de ces jours (AAAA-MM-JJ). */
    fun importerJours(jours: Set<String>) = occuper { consulter(jours) }

    private suspend fun consulter(jours: Set<String>): Message? {
        val bilan = actualisation.lancer(ouvrirDossier(lireLien(LIEN_LECTURE)), jours)
        activite.update { it.copy(attente = bilan.attente, alerte = bilan.alerte) }
        retenirAttente(bilan.attente)
        return when {
            bilan.manquants > 0 -> Message("${bilan.manquants} loi(s) n’ont pas pu être lues. Réessayez plus tard.", true)
            jours.isEmpty() -> null
            else -> Message(if (bilan.nouveaux > 1) "${bilan.nouveaux} lois ajoutées." else "${bilan.nouveaux} loi ajoutée.", false)
        }
    }

    fun voter(uid: String, choix: Choix) {
        if (choix == etat.value.votes[uid]) return
        viewModelScope.launch { dao.voter(VoteEntite(uid, choix.code, LocalDate.now().toString())) }
    }

    fun marquerFavori(uid: String, favori: Boolean) {
        viewModelScope.launch { dao.marquer(uid, favori) }
    }

    /** Le scrutin redevient « à voter », et sort des favoris. */
    fun annulerVote(uid: String) {
        viewModelScope.launch { dao.annulerVote(uid) }
    }

    /** Le texte complet de la loi, téléchargé à la demande. */
    suspend fun texte(uid: String): Lecture<TexteLoi> = document({ it.texte }, uid, actualisation::texte)

    /** Un des débats de la loi, téléchargé à la demande. `rang` : sa place dans la liste. */
    suspend fun debat(uid: String, rang: Int): Lecture<Transcription> = document({ it.debats.getOrNull(rang)?.fichier }, uid, actualisation::debat)

    private suspend fun <T : Any> document(
        fichier: (Scrutin) -> String?, uid: String, lire: suspend (Dossier, String) -> T,
    ): Lecture<T> = withContext(Dispatchers.Default) {
        val nom = etat.first { it.charge }.scrutin(uid)?.second?.let(fichier) ?: return@withContext Lecture.Echec("Ce document n’est pas publié.")
        try {
            @Suppress("UNCHECKED_CAST") // un fichier est toujours lu de la même façon
            val connu = documents[nom] as T?
            Lecture.Pret(connu ?: lire(ouvrirDossier(lireLien(LIEN_LECTURE)), nom).also {
                if (documents.size >= DOCUMENTS_GARDES) documents.clear()
                documents[nom] = it
            })
        } catch (e: ErreurPcloud) {
            Lecture.Echec(e.message.orEmpty())
        }
    }

    private val _direct = MutableStateFlow<Lecture<Direct>>(Lecture.EnCours)
    val direct: StateFlow<Lecture<Direct>> = _direct

    /** Relit ce que l'Assemblée filme. Une panne passagère laisse la dernière liste, sauf si `depuisZero`. */
    suspend fun lireDirect(depuisZero: Boolean) {
        if (_direct.value is Lecture.Echec) _direct.value = Lecture.EnCours
        try {
            _direct.value = Lecture.Pret(assemblee.lire())
        } catch (_: IOException) {
            if (depuisZero || _direct.value !is Lecture.Pret) _direct.value = Lecture.Echec("Le site de l’Assemblée ne répond pas. Vérifiez la connexion.")
        }
    }

    fun montrerDisparus(visibles: Boolean) {
        disparusVisibles.value = visibles
        retenirDisparus(visibles)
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
