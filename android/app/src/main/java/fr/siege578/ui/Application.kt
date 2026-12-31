package fr.siege578.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.siege578.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pages ouvertes, de la première à la dernière, séparées par « | » ; vide : l'accueil. */
private const val ACCUEIL = ""
private const val PARAMETRES = "parametres"
private const val MES_VOTES = "mes-votes"
private const val CALENDRIER = "calendrier"
private const val CREDITS = "credits"
private const val AIDE = "aide"
private const val DOMAINES = "domaines"
private const val VOTE = "vote:"
private const val GROUPE = "groupe:"
private const val DEPUTE = "depute:"
private const val DEBAT = "debat:"
private const val TEXTE = "texte:"
private const val DIFFUSION = "direct:"

private class Onglet(val nom: String, @DrawableRes val icone: Int)

private val ONGLETS = listOf(
    Onglet("À voter", R.drawable.icone_urne), Onglet("Mes votes", R.drawable.icone_coche),
    Onglet("Bilan", R.drawable.icone_bilan), Onglet("Direct", R.drawable.icone_direct),
    Onglet("Rechercher", R.drawable.icone_loupe),
)
private const val A_VOTER = 0
private const val VOTES = 1
private const val BILAN = 2
private const val DIRECT = 3

/** Le site met la liste des directs à jour toutes les minutes. */
private const val UNE_MINUTE = 60_000L

@Composable
fun Application(
    modele: VotesViewModel, nouvelleVersion: String? = null, annonces: Boolean = false, onAnnonces: (Boolean) -> Unit = {},
    /** Chaque nouvelle valeur ramène à « À voter ». */
    retoursAccueil: Int = 0,
    /** Ouvre l'application sur le tutoriel. */
    tutorielDabord: Boolean = false, onTutorielFini: () -> Unit = {},
    onModeClair: (Boolean) -> Unit = {},
    /** La salle des séances derrière les 5 onglets. */
    salle: Boolean = false, onSalle: (Boolean) -> Unit = {},
    /** Vrai juste avant qu'Android demande l'autorisation des notifications ; `onNotifications` pose la question. */
    notificationsDabord: Boolean = false, onNotifications: () -> Unit = {},
) {
    var tutoriel by rememberSaveable { mutableStateOf(tutorielDabord) }
    val etat by modele.etat.collectAsStateWithLifecycle()
    var pile by rememberSaveable { mutableStateOf(ACCUEIL) }
    val page = pile.substringAfterLast('|')
    val ouvrir = { suivante: String -> pile = if (pile == ACCUEIL) suivante else "$pile|$suivante" }
    var onglet by rememberSaveable { mutableIntStateOf(0) }
    val bandeau = remember { SnackbarHostState() }
    val portee = rememberCoroutineScope()
    // Chaque page ouverte garde ses menus et sa position tant qu'on peut y revenir.
    val pages = rememberSaveableStateHolder()
    val retour = {
        pages.removeState(pile)
        pile = pile.substringBeforeLast('|', ACCUEIL)
    }

    val calendrier = { modele.chercher(); ouvrir(CALENDRIER) }

    LaunchedEffect(retoursAccueil) {
        if (retoursAccueil > 0) {
            if (pile != ACCUEIL) pages.removeState(pile)
            pile = ACCUEIL
            onglet = A_VOTER
        }
    }
    LaunchedEffect(etat.message) {
        val message = etat.message ?: return@LaunchedEffect
        bandeau.showSnackbar(message.texte, withDismissAction = message.erreur)
        modele.effacerMessage()
    }
    val direct by modele.direct.collectAsStateWithLifecycle()
    if (!tutoriel && (page.startsWith(DIFFUSION) || page == ACCUEIL && onglet == DIRECT)) SuivreDirect(modele)
    val chercherDirect: () -> Unit = { portee.launch { modele.lireDirect(depuisZero = true) } }

    BackHandler(enabled = page == ACCUEIL && onglet != A_VOTER) { onglet = A_VOTER }
    BackHandler(enabled = page != ACCUEIL, onBack = retour)

    // Une seule salle pour les 5 onglets : passer de l'un à l'autre ne change pas la vue.
    if (salle) FondSalle(visible = page == ACCUEIL && !tutoriel && !notificationsDabord, Modifier.fillMaxSize())

    if (tutoriel) {
        EcranTutoriel { tutoriel = false; onTutorielFini() }
        return
    }
    if (notificationsDabord) return EcranNotifications(onNotifications)

    Scaffold(
        // Sur la page d'une loi, le message laisse voir la barre du bas.
        snackbarHost = { SnackbarHost(bandeau, Modifier.padding(bottom = if (page.startsWith(VOTE)) HAUTEUR_BARRE_VOTE else 0.dp)) },
        bottomBar = { if (page == ACCUEIL) BarreOnglets(onglet, etat.aVoter.size) { onglet = it } },
        containerColor = Color.Transparent,
    ) { marges ->
        Column(Modifier.fillMaxSize().padding(marges)) {
            // Devant l'ombre du titre, qui monte jusqu'en haut de l'écran.
            if (etat.enCours) LinearProgressIndicator(Modifier.fillMaxWidth().zIndex(1f))
            // Chaque onglet garde aussi son filtre et sa position.
            pages.SaveableStateProvider(if (page == ACCUEIL) "onglet-$onglet" else pile) { CompositionLocalProvider(LocalSalle provides (salle && page == ACCUEIL)) { when {
                page == PARAMETRES -> EcranParametres(etat, modele::montrerDisparus, annonces, onAnnonces, { tutoriel = true }, onModeClair, salle, onSalle, retour)
                page == CREDITS -> EcranCredits(retour)
                page == AIDE -> EcranAide(retour)
                page == DOMAINES -> EcranDomaines(etat, { ouvrir(GROUPE + it) }, retour)
                page == MES_VOTES -> EcranMesVotes(modele, etat.votes.size, retour)
                page == CALENDRIER -> EcranCalendrier(etat, retour, modele::chercher) { jours ->
                    modele.importerJours(jours)
                    retour()
                }
                page.startsWith(VOTE) -> {
                    val uid = page.removePrefix(VOTE)
                    val trouve = etat.scrutin(uid)
                    if (trouve != null) {
                        val (loi, scrutin) = trouve
                        val suivante = etat.suivante(uid)
                        // Seules les lois ouvertes depuis « À voter » s'enchaînent.
                        val enchainer = {
                            pages.removeState(pile)
                            if (suivante == null) {
                                pile = ACCUEIL
                                onglet = BILAN
                            } else pile = VOTE + suivante
                        }.takeIf { onglet == A_VOTER && pile == page }
                        EcranVote(scrutin, loi.titre, etat.groupes, etat.votes[uid], { modele.voter(uid, it) }, retour,
                            etat.deputes[uid].orEmpty(), { ouvrir(DEPUTE + it) }, { modele.annulerVote(uid) },
                            { ouvrir(TEXTE + uid) }, { rang -> ouvrir("$DEBAT$uid:$rang") }, resteAVoter = suivante != null, onSuivante = enchainer,
                            favori = uid in etat.favoris, onFavori = { modele.marquerFavori(uid, it) })
                    } else if (etat.charge) {
                        LaunchedEffect(Unit) { retour() }
                    }
                }
                page.startsWith(DEBAT) -> {
                    val (uid, rang) = page.removePrefix(DEBAT).split(':')
                    var essai by remember { mutableIntStateOf(0) }
                    val lecture by lireEnLigne(page, essai) { modele.debat(uid, rang.toInt()) }
                    EcranDebat(lecture, etat.scrutin(uid)?.second?.fiche?.titreSimple.orEmpty(), etat.groupes, retour) { essai++ }
                }
                page.startsWith(TEXTE) -> {
                    var essai by remember { mutableIntStateOf(0) }
                    val lecture by lireEnLigne(page, essai) { modele.texte(page.removePrefix(TEXTE)) }
                    EcranTexte(lecture, retour) { essai++ }
                }
                page.startsWith(DIFFUSION) -> EcranDiffusion(page.removePrefix(DIFFUSION).toInt(), direct, retour, chercherDirect)
                page.startsWith(GROUPE) ->
                    EcranGroupe(page.removePrefix(GROUPE), etat, { ouvrir(VOTE + it) }, retour, { ouvrir(DEPUTE + it) })
                page.startsWith(DEPUTE) ->
                    EcranDepute(page.removePrefix(DEPUTE), etat, { ouvrir(VOTE + it) }, retour)
                else -> {
                    BarreAccueil(
                        ONGLETS[onglet].nom.takeIf { onglet != A_VOTER },
                        listOf(
                            "Ajouter des lois" to calendrier, "Sauvegarde" to { ouvrir(MES_VOTES) }, "Paramètres" to { ouvrir(PARAMETRES) },
                            "Aide" to { ouvrir(AIDE) }, "Crédits" to { ouvrir(CREDITS) },
                        ),
                    )
                    if (nouvelleVersion != null) BandeauVersion(nouvelleVersion)
                    etat.alerte?.let { BandeauRobot(it) }
                    when (onglet) {
                        A_VOTER -> EcranAVoter(etat, { ouvrir(VOTE + it) }, { modele.importerJours(etat.joursNouveaux) }, calendrier, modele::chercher) { onglet = BILAN }
                        VOTES -> EcranVotes(etat, { ouvrir(VOTE + it) }, modele::marquerFavori) { onglet = A_VOTER }
                        BILAN -> EcranTableau(etat, { ouvrir(GROUPE + it) }, { ouvrir(DEPUTE + it) }, { ouvrir(DOMAINES) }) { onglet = A_VOTER }
                        DIRECT -> EcranDirect(direct, { ouvrir(DIFFUSION + it) }, chercherDirect)
                        else -> EcranRecherche(etat, { ouvrir(GROUPE + it) }, { ouvrir(DEPUTE + it) }) { ouvrir(VOTE + it) }
                    }
                }
            } } }
        }
    }
}

/** Les pages principales, sous le pouce ; `reste` : lois à voter. */
@Composable
fun BarreOnglets(actif: Int, reste: Int, onChoisir: (Int) -> Unit) = Column {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        ONGLETS.forEachIndexed { i, onglet ->
            NavigationBarItem(
                selected = i == actif, onClick = { onChoisir(i) },
                icon = {
                    BadgedBox({
                        if (i == A_VOTER && reste > 0) Badge(
                            Modifier.offset(x = 8.dp),
                            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) { Text(if (reste > 99) "99+" else "$reste") }
                    }) { Icon(painterResource(onglet.icone), contentDescription = null, Modifier.size(24.dp)) }
                },
                // L'icône et son nombre ne sont pas lus par les lecteurs d'écran : le nom le dit.
                label = {
                    val dit = if (i == A_VOTER && reste > 0) "${onglet.nom}, $reste" else onglet.nom
                    Text(onglet.nom, Modifier.semantics { contentDescription = dit }, maxLines = 1, softWrap = false, fontSize = 11.sp, letterSpacing = 0.sp)
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Vues d'une même page, sur une seule ligne. */
@Composable
fun Onglets(titres: List<String>, actif: Int, onChoisir: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).panneau().selectableGroup().padding(4.dp),
) {
    titres.forEachIndexed { i, titre ->
        val choisi = i == actif
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(FORME)
                .background(if (choisi) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .selectable(choisi, role = Role.Tab) { onChoisir(i) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                titre, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                color = if (choisi) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Le titre de la page, ou le logo s'il est nul, puis le menu. */
@Composable
fun BarreAccueil(titre: String?, menu: List<Pair<String, () -> Unit>>) = Row(
    Modifier.fillMaxWidth().hautSurSalle().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (titre == null) Enseigne(Modifier.weight(1f))
    else Text(
        titre, Modifier.weight(1f).semantics { heading() }, maxLines = 1,
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black,
    )
    Box {
        var ouvert by remember { mutableStateOf(false) }
        IconButton({ ouvert = true }) {
            Icon(painterResource(R.drawable.icone_menu), "Menu", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(ouvert, { ouvert = false }) {
            for ((nom, action) in menu) DropdownMenuItem({ Text(nom) }, { ouvert = false; action() })
        }
    }
}

@Composable
fun Logo(taille: Dp) = Box(
    Modifier.size(taille).clip(RoundedCornerShape(taille * 0.26f)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(taille * 0.26f)),
    contentAlignment = Alignment.Center,
) {
    // Une icône Android déborde de son cadre : seuls les deux tiers du centre se voient.
    for (couche in listOf(R.drawable.icone_fond, R.drawable.icone_avant)) {
        Image(painterResource(couche), contentDescription = null, Modifier.requiredSize(taille * 1.5f))
    }
}

/** Logo et nom de l'application, « 578 » à la couleur du siège allumé. */
@Composable
private fun Enseigne(modifier: Modifier) = Row(
    modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Logo(38.dp)
    Text(
        buildAnnotatedString {
            append("Siège ")
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("578") }
        },
        Modifier.semantics { heading() }, maxLines = 1,
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black,
    )
}

/** Tant que la page est à l'écran, la liste des directs est relue. */
@Composable
private fun SuivreDirect(modele: VotesViewModel) {
    val cycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(cycle) {
        cycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            modele.lireDirect(depuisZero = true)
            while (true) {
                delay(UNE_MINUTE)
                modele.lireDirect(depuisZero = false)
            }
        }
    }
}

/** Relit le document quand `essai` change. */
@Composable
private fun <T> lireEnLigne(page: String, essai: Int, lire: suspend () -> Lecture<T>): State<Lecture<T>> =
    produceState<Lecture<T>>(Lecture.EnCours, page, essai) {
        value = Lecture.EnCours
        value = lire()
    }
