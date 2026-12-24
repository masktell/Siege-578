package fr.siege578.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.siege578.R

/** Pages ouvertes, de la première à la dernière, séparées par « | » ; vide : l'accueil. */
private const val ACCUEIL = ""
private const val PARAMETRES = "parametres"
private const val MES_VOTES = "mes-votes"
private const val CALENDRIER = "calendrier"
private const val CREDITS = "credits"
private const val VOTE = "vote:"
private const val GROUPE = "groupe:"
private const val DEPUTE = "depute:"
private const val DEBAT = "debat:"
private const val TEXTE = "texte:"

private val ONGLETS = listOf("À voter", "Votés", "Tableau de bord", "Recherche")

@Composable
fun Application(modele: VotesViewModel, nouvelleVersion: String? = null) {
    val etat by modele.etat.collectAsStateWithLifecycle()
    var pile by rememberSaveable { mutableStateOf(ACCUEIL) }
    val page = pile.substringAfterLast('|')
    val ouvrir = { suivante: String -> pile = if (pile == ACCUEIL) suivante else "$pile|$suivante" }
    var onglet by rememberSaveable { mutableIntStateOf(0) }
    val bandeau = remember { SnackbarHostState() }
    // Chaque page ouverte garde ses menus et sa position tant qu'on peut y revenir.
    val pages = rememberSaveableStateHolder()
    val retour = {
        pages.removeState(pile)
        pile = pile.substringBeforeLast('|', ACCUEIL)
    }

    LaunchedEffect(etat.message) {
        val message = etat.message ?: return@LaunchedEffect
        bandeau.showSnackbar(message.texte, withDismissAction = message.erreur)
        modele.effacerMessage()
    }
    BackHandler(enabled = page != ACCUEIL, onBack = retour)

    Scaffold(snackbarHost = { SnackbarHost(bandeau) }, containerColor = Color.Transparent) { marges ->
        Column(Modifier.fillMaxSize().padding(marges)) {
            if (etat.enCours) LinearProgressIndicator(Modifier.fillMaxWidth())
            pages.SaveableStateProvider(pile) { when {
                page == PARAMETRES -> EcranParametres(retour)
                page == CREDITS -> EcranCredits(retour)
                page == MES_VOTES -> EcranMesVotes(modele, etat.votes.size, retour)
                page == CALENDRIER -> EcranCalendrier(etat, retour) { jours ->
                    modele.importerJours(jours)
                    retour()
                }
                page.startsWith(VOTE) -> {
                    val uid = page.removePrefix(VOTE)
                    val trouve = etat.scrutin(uid)
                    if (trouve != null) {
                        val (loi, scrutin) = trouve
                        EcranVote(scrutin, loi.titre, etat.groupes, etat.votes[uid], { modele.voter(uid, it) }, retour,
                            etat.deputes[uid].orEmpty(), { ouvrir(DEPUTE + it) }, { modele.annulerVote(uid) },
                            { ouvrir(TEXTE + uid) }, { rang -> ouvrir("$DEBAT$uid:$rang") })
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
                page.startsWith(GROUPE) ->
                    EcranGroupe(page.removePrefix(GROUPE), etat, { ouvrir(VOTE + it) }, retour, { ouvrir(DEPUTE + it) })
                page.startsWith(DEPUTE) ->
                    EcranDepute(page.removePrefix(DEPUTE), etat, { ouvrir(VOTE + it) }, retour)
                else -> {
                    BarreAccueil(etat, { modele.chercher(); ouvrir(CALENDRIER) }, { ouvrir(PARAMETRES) }, { ouvrir(MES_VOTES) }, { ouvrir(CREDITS) })
                    if (nouvelleVersion != null) BandeauVersion(nouvelleVersion)
                    Onglets(ONGLETS, onglet, nombresDeVotes(etat)) { onglet = it }
                    when (onglet) {
                        2 -> EcranTableau(etat, { ouvrir(GROUPE + it) }, { ouvrir(DEPUTE + it) })
                        3 -> EcranRecherche(etat, { ouvrir(GROUPE + it) }, { ouvrir(DEPUTE + it) })
                        else -> EcranListe(etat, aVoter = onglet == 0, { ouvrir(VOTE + it) })
                    }
                }
            } }
        }
    }
}

/** Nombre de votes à faire, puis de votes faits, pour les deux premiers onglets ; rien tant qu'il n'y en a aucun. */
fun nombresDeVotes(etat: EtatApp): List<Int> =
    if (etat.scrutins.isEmpty()) emptyList() else etat.scrutins.count { it.uid in etat.votes }.let { faits -> listOf(etat.scrutins.size - faits, faits) }

/** Onglets sur une seule ligne, plus larges quand leur nom est long. `nombres` s'affichent après les premiers titres. */
@Composable
fun Onglets(titres: List<String>, actif: Int, nombres: List<Int> = emptyList(), onChoisir: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).panneau().selectableGroup().padding(4.dp),
) {
    titres.forEachIndexed { i, titre ->
        val choisi = i == actif
        val nombre = nombres.getOrNull(i)?.toString()
        Row(
            Modifier.weight(4f + titre.length + (nombre?.let { it.length + 1 } ?: 0)).heightIn(min = 40.dp).clip(FORME)
                .background(if (choisi) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .selectable(choisi, role = Role.Tab) { onChoisir(i) },
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                titre, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                color = if (choisi) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (nombre != null) Text(
                nombre, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun BarreAccueil(etat: EtatApp, onActualiser: () -> Unit, onParametres: () -> Unit, onMesVotes: () -> Unit, onCredits: () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Enseigne(Modifier.weight(1f))
    val nouveaux = etat.nouveaux
    BoutonIcone(
        R.drawable.icone_actualiser, if (nouveaux > 0) "Actualiser, $nouveaux nouveaux votes" else "Actualiser",
        onActualiser, actif = !etat.enCours, nombre = nouveaux,
    )
    Box {
        var ouvert by remember { mutableStateOf(false) }
        BoutonIcone(R.drawable.icone_menu, "Menu", { ouvert = true })
        DropdownMenu(ouvert, { ouvert = false }) {
            DropdownMenuItem({ Text("Paramètres") }, { ouvert = false; onParametres() })
            DropdownMenuItem({ Text("Sauvegarde") }, { ouvert = false; onMesVotes() })
            DropdownMenuItem({ Text("Crédits") }, { ouvert = false; onCredits() })
        }
    }
}

/** Bouton carré ; `nombre`, s'il n'est pas nul, s'affiche dans son coin. */
@Composable
private fun BoutonIcone(@DrawableRes icone: Int, nom: String, onClick: () -> Unit, actif: Boolean = true, nombre: Int = 0) =
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        BadgedBox({
            if (nombre > 0) Badge(
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text(if (nombre > 99) "99+" else "$nombre", Modifier.clearAndSetSemantics {}) }
        }) {
            Box(Modifier.size(38.dp).panneau().clickable(actif, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
                Icon(painterResource(icone), nom, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = if (actif) 1f else 0.4f))
            }
        }
    }

/** Logo et nom de l'application, « 578 » à la couleur du siège allumé. */
@Composable
private fun Enseigne(modifier: Modifier) = Row(
    modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // Une icône Android déborde de son cadre : seuls les deux tiers du centre se voient.
        for (couche in listOf(R.drawable.icone_fond, R.drawable.icone_avant)) {
            Image(painterResource(couche), contentDescription = null, Modifier.requiredSize(57.dp))
        }
    }
    Text(
        buildAnnotatedString {
            append("Siège ")
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("578") }
        },
        Modifier.semantics { heading() }, maxLines = 1,
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black,
    )
}

/** Relit le document quand `essai` change. */
@Composable
private fun <T> lireEnLigne(page: String, essai: Int, lire: suspend () -> Lecture<T>): State<Lecture<T>> =
    produceState<Lecture<T>>(Lecture.EnCours, page, essai) {
        value = Lecture.EnCours
        value = lire()
    }
