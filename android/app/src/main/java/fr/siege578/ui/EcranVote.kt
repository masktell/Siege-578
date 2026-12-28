package fr.siege578.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.siege578.donnees.Choix
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.Modification
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Question
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute
import kotlinx.coroutines.launch

private val CADRE = RoundedCornerShape(16.dp)

/** Place laissée à la barre de vote sous un message. */
val HAUTEUR_BARRE_VOTE = 112.dp

/**
 * Avant le vote, la loi expliquée. Auteurs, groupes, titre officiel, résultat, positions et débats n'apparaissent
 * qu'une fois le choix fait : ils influenceraient le vote. Après, le résultat d'abord, et la loi reste à relire.
 * `onSuivante` : ce que fait le bouton du bas après le vote ; nul, il n'y en a pas.
 */
@Composable
fun EcranVote(
    scrutin: Scrutin,
    loiTitre: String,
    groupes: Map<String, GroupeEntite>,
    choix: Choix?,
    onVoter: (Choix) -> Unit,
    onRetour: () -> Unit,
    deputes: List<VoteDepute> = emptyList(),
    onDepute: (String) -> Unit = {},
    onAnnuler: () -> Unit = {},
    onTexte: () -> Unit = {},
    onDebat: (Int) -> Unit = {},
    resteAVoter: Boolean = false,
    onSuivante: (() -> Unit)? = null,
    favori: Boolean = false,
    onFavori: (Boolean) -> Unit = {},
) {
    // Hors des deux vues : annuler le vote ramène là où on lisait.
    val lecture = rememberScrollState()
    val resultat = rememberScrollState()
    var relire by rememberSaveable { mutableStateOf(false) }
    val portee = rememberCoroutineScope()
    if (choix == null) {
        LaunchedEffect(Unit) {
            relire = false
            resultat.scrollTo(0)
        }
        return Column(Modifier.fillMaxSize()) {
            Fiche(scrutin, loiTitre, false, lecture, onTexte, onRetour, Modifier.weight(1f))
            BarreBas { Bulletin("Et vous, que votez-vous ?", null, onVoter) }
        }
    }
    if (relire) {
        BackHandler { relire = false }
        return Fiche(scrutin, loiTitre, true, lecture, onTexte, { relire = false }, Modifier.fillMaxSize())
    }
    val titrePasse by rememberTitrePasse(resultat)
    Column(Modifier.fillMaxSize()) {
        Retour(onRetour, scrutin.fiche.titreSimple.takeIf { titrePasse }) { Etoile(favori, onFavori) }
        Column(
            Modifier.weight(1f).verticalScroll(resultat).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TitreLoi(scrutin.fiche.titreSimple)
                Discret("Votée à l’Assemblée le ${dateCourte(scrutin.date)}")
            }
            VotreVote(choix, onVoter, onAnnuler)
            Resultats(scrutin, groupes, deputes, onDepute, onDebat) {
                portee.launch { lecture.scrollTo(0) }
                relire = true
            }
        }
        if (onSuivante != null) BarreBas {
            Button(onSuivante, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(if (resteAVoter) "Loi suivante" else "Voir mon bilan") }
        }
    }
}

@Composable
private fun TitreLoi(titre: String) = Text(
    titre, Modifier.semantics { heading() },
    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 31.sp), fontWeight = FontWeight.Bold,
)

/** Vrai quand le grand titre a quitté l'écran : la barre du haut le rappelle alors en petit. */
@Composable
private fun rememberTitrePasse(defilement: ScrollState): State<Boolean> {
    val hauteur = with(LocalDensity.current) { 80.dp.toPx() }
    return remember(defilement) { derivedStateOf { defilement.value > hauteur } }
}

/** Barre toujours visible sous la page. */
@Composable
private fun BarreBas(contenu: @Composable ColumnScope.() -> Unit) = Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), content = contenu)
}

private const val ESSENTIEL = "L’essentiel"
private const val LOI = "La loi"
private const val CHANGEMENTS = "Changements"
private const val ARGUMENTS = "Arguments"

/** La loi en quatre parties ; la rangée du haut montre celle qu'on lit et mène aux autres. */
@Composable
private fun Fiche(
    scrutin: Scrutin, loiTitre: String, avecGroupes: Boolean, defilement: ScrollState, onTexte: () -> Unit, onRetour: () -> Unit,
    modifier: Modifier,
) = Column(modifier) {
    val fiche = scrutin.fiche
    val parties = listOfNotNull(
        ESSENTIEL, LOI, CHANGEMENTS.takeIf { fiche.modifications.isNotEmpty() }, ARGUMENTS.takeIf { fiche.questions.isNotEmpty() },
    )
    val places = remember { mutableStateMapOf<String, Int>() }
    val portee = rememberCoroutineScope()
    val marge = with(LocalDensity.current) { 80.dp.toPx() }
    val lue by remember(parties) {
        derivedStateOf {
            if (defilement.value > 0 && defilement.value == defilement.maxValue) parties.last()
            else parties.lastOrNull { (places[it] ?: Int.MAX_VALUE) <= defilement.value + marge } ?: ESSENTIEL
        }
    }
    val titrePasse by rememberTitrePasse(defilement)
    Retour(onRetour, fiche.titreSimple.takeIf { titrePasse })
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (partie in parties) {
            val vue = remember { BringIntoViewRequester() }
            // Sur un petit écran, la rangée défile pour montrer la partie lue.
            LaunchedEffect(partie == lue) { if (partie == lue) vue.bringIntoView() }
            Puce(partie, partie == lue, Modifier.bringIntoViewRequester(vue), serre = true) {
                portee.launch { defilement.animateScrollTo(places[partie] ?: 0) }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    @Composable
    fun Partie(nom: String, contenu: @Composable ColumnScope.() -> Unit) = Column(
        Modifier.fillMaxWidth().onPlaced { places[nom] = it.positionInParent().y.toInt() }.padding(top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = contenu,
    )
    Column(Modifier.weight(1f).verticalScroll(defilement).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
        Partie(ESSENTIEL) {
            TitreLoi(fiche.titreSimple)
            Discret("${dateCourte(scrutin.date)} · ${minutesDeLecture(fiche)} min de lecture")
            TexteFiche(fiche.resume)
            Encadre("Si le pour gagne", fiche.siPour, VERT)
            Encadre("Si le contre gagne", fiche.siContre, ROUGE)
            Encadre("Aujourd’hui", fiche.aujourdhui)
            Encadre("D’où vient cette loi", fiche.contexte)
            Encadre("En chiffres", fiche.enChiffres)
        }
        Partie(LOI) {
            Liste("Ce que dit la loi", fiche.articles) { article ->
                Accroche(article.accroche)
                TexteFiche(article.texte)
            }
            EnteteLien("Lire le texte de loi en entier", onTexte)
            Discret("Dossier : $loiTitre")
        }
        if (CHANGEMENTS in parties) Partie(CHANGEMENTS) {
            Liste("Les changements demandés", fiche.modifications) { Changement(it, avecGroupes) }
        }
        if (ARGUMENTS in parties) Partie(ARGUMENTS) {
            Liste("Les arguments, face à face", fiche.questions) { FaceAFace(it, avecGroupes) }
        }
    }
}

/** Une partie de la page : ses éléments, séparés par un trait fin. */
@Composable
private fun <T> Liste(titre: String, elements: List<T>, contenu: @Composable (T) -> Unit) {
    if (elements.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Intertitre(titre, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp))
        elements.forEachIndexed { rang, element ->
            if (rang > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { contenu(element) }
        }
    }
}

@Composable
private fun Accroche(texte: String) = Text(
    texte, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), fontWeight = FontWeight.Bold, color = Color.White,
)

/** Un changement demandé et ce qu'il est devenu ; ses auteurs seulement après le vote. */
@Composable
private fun Changement(m: Modification, avecAuteurs: Boolean) {
    Accroche(m.accroche)
    TexteFiche(m.texte)
    val teinte = when (m.sort) {
        "acceptée" -> VERT
        "refusée" -> ROUGE
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(m.sort.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, color = teinte, fontWeight = FontWeight.Bold)
    if (m.raison.isNotBlank()) {
        var ouvert by rememberSaveable(m.accroche) { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { ouvert = !ouvert }
                .semantics { stateDescription = if (ouvert) "Ouvert" else "Fermé" },
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Pourquoi ?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Chevron(ouvert)
        }
        if (ouvert) TexteFiche(m.raison)
    }
    if (avecAuteurs && m.auteurs.isNotEmpty()) Discret(
        "Demandé par : " + m.auteurs.joinToString { if (it.groupe.isBlank()) it.nom else "${it.nom} (${it.groupe})" },
    )
}

/** Une question, et la réponse de chaque camp l'une sous l'autre ; les groupes seulement après le vote. */
@Composable
private fun FaceAFace(q: Question, avecGroupes: Boolean) {
    Accroche(q.question)
    for ((titre, reponse, teinte) in listOf(Triple("Oui", q.oui, VERT), Triple("Non", q.non, ROUGE))) {
        Column(
            Modifier.fillMaxWidth().padding(top = 4.dp).panneau(teinte).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Intertitre(titre, teinte)
            TexteFiche(reponse.texte)
            if (avecGroupes && reponse.groupes.isNotEmpty()) Discret("Porté par : ${reponse.groupes.joinToString()}")
        }
    }
}

@Composable
private fun Discret(texte: String) = Text(texte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Intertitre(
    texte: String, couleur: Color = MaterialTheme.colorScheme.primary, style: TextStyle = MaterialTheme.typography.titleSmall,
) = Text(texte, Modifier.semantics { heading() }, style = style, color = couleur, fontWeight = FontWeight.Bold)

@Composable
private fun Encadre(titre: String, texte: String, teinte: Color = MaterialTheme.colorScheme.primary) {
    if (texte.isBlank()) return
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Intertitre(titre, teinte)
        TexteFiche(texte)
    }
}

/** Le choix fait ; « Modifier » rouvre le bulletin. */
@Composable
private fun VotreVote(choix: Choix, onVoter: (Choix) -> Unit, onAnnuler: () -> Unit) {
    var modifie by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().panneau(couleurChoix(choix)).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Votre vote : ${choix.libelle.lowercase()}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            TextButton({ modifie = !modifie }, Modifier.heightIn(min = 48.dp)) { Text(if (modifie) "Fermer" else "Modifier") }
        }
        if (modifie) {
            Bulletin(null, choix) {
                modifie = false
                onVoter(it)
            }
            TextButton(onAnnuler, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) { Text("Annuler mon vote") }
        }
    }
}

/** Trois choix de même taille et de même couleur, pour n'en favoriser aucun ; le choix fait prend la sienne. */
@Composable
private fun Bulletin(question: String?, choix: Choix?, onVoter: (Choix) -> Unit) {
    if (question != null) Text(question, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in Choix.entries) {
            val choisi = option == choix
            val teinte = if (choisi) couleurChoix(option) else MaterialTheme.colorScheme.primary
            Box(
                Modifier.weight(1f).heightIn(min = 52.dp).clip(FORME)
                    .background(if (choisi) teinte else MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.5.dp, teinte, FORME)
                    .selectable(selected = choisi, role = Role.RadioButton) { onVoter(option) }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option.libelle, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    color = if (choisi) MaterialTheme.colorScheme.onPrimary else teinte,
                )
            }
        }
    }
}

/** Le résultat et l'hémicycle, puis le détail en menus déroulants fermés. */
@Composable
private fun Resultats(
    scrutin: Scrutin, groupes: Map<String, GroupeEntite>, deputes: List<VoteDepute>, onDepute: (String) -> Unit,
    onDebat: (Int) -> Unit, onRelire: () -> Unit,
) {
    val r = scrutin.resultat
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Intertitre("Résultat à l’Assemblée")
        Text(r.sort.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleLarge)
        BarreVoix(r.pour, r.contre, r.abstentions)
        if (deputes.isEmpty()) Text(voix(r.pour, r.contre, r.abstentions), style = MaterialTheme.typography.bodyLarge)
        else {
            val sansVote = deputes.count { it.vote == null }
            Compteurs(listOfNotNull(
                Triple(r.pour, "Pour", Choix.POUR), Triple(r.contre, "Contre", Choix.CONTRE),
                Triple(r.abstentions, Choix.ABSTENTION.libelle, Choix.ABSTENTION), Triple(sansVote, "Non-votant", null).takeIf { sansVote > 0 },
            ))
            Hemicycle(deputes, groupes, onDepute)
        }
    }
    Volet("Qui a voté quoi ?") {
        // Les plus nombreux à voter d'abord ; ceux dont personne n'a voté à la fin.
        for (g in scrutin.groupes.sortedByDescending { it.pour + it.contre + it.abstentions }) {
            LigneGroupe(g, groupes[g.organeRef], deputes.filter { it.groupe == g.organeRef }, onDepute)
        }
    }
    // Les comptes rendus nomment élus et groupes, et donnent les résultats : seulement après le vote.
    if (scrutin.debats.isNotEmpty()) Volet("Les débats et les vidéos") {
        scrutin.debats.forEachIndexed { rang, d -> EnteteLien("${dateCourte(d.date)} · ${d.titre}") { onDebat(rang) } }
    }
    EnteteLien("Relire la loi, avec les partis", onRelire)
    Volet("Titre officiel") {
        Text(
            scrutin.titreOfficiel.replaceFirstChar { it.uppercase() }, Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Part de chaque choix parmi les votants. */
@Composable
private fun BarreVoix(pour: Int, contre: Int, abstentions: Int) = Row(
    Modifier.fillMaxWidth().height(8.dp).clip(FORME).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp),
) {
    for ((nombre, choix) in listOf(pour to Choix.POUR, contre to Choix.CONTRE, abstentions to Choix.ABSTENTION)) {
        if (nombre > 0) Box(Modifier.weight(nombre.toFloat()).fillMaxHeight().background(couleurChoix(choix)))
    }
}

private fun voix(pour: Int, contre: Int, abstentions: Int) = "$pour pour · $contre contre · $abstentions abstention" + if (abstentions > 1) "s" else ""

/** Groupe à la couleur de sa position ; le toucher montre le vote de chacun de ses députés. */
@Composable
private fun LigneGroupe(position: PositionGroupe, groupe: GroupeEntite?, membres: List<VoteDepute>, onDepute: (String) -> Unit) {
    var ouvert by rememberSaveable(position.organeRef) { mutableStateOf(false) }
    val choix = Choix.deCode(position.choix)
    val votants = position.pour + position.contre + position.abstentions
    Row(
        Modifier.fillMaxWidth().panneau(couleurChoix(choix)).heightIn(min = 48.dp).clickable(enabled = membres.isNotEmpty()) { ouvert = !ouvert }
            .semantics(mergeDescendants = true) { stateDescription = choix?.libelle ?: "Sans position" }
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Pastille(groupe)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(groupe?.nom ?: "Groupe inconnu", style = MaterialTheme.typography.bodyMedium)
            if (votants == 0) Text(
                "Aucun vote", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else BarreVoix(position.pour, position.contre, position.abstentions)
        }
        if (votants > 0) Text(
            "$votants", Modifier.semantics { contentDescription = voix(position.pour, position.contre, position.abstentions) },
            style = MaterialTheme.typography.labelLarge, fontFamily = CHIFFRES,
        )
        if (membres.isNotEmpty()) Chevron(ouvert)
    }
    if (ouvert) Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Pour, contre, abstention, puis ceux qui n'ont pas voté.
        val ordre = Choix.entries.map { it.code } + null
        for (d in membres.sortedBy { ordre.indexOf(it.vote) }) LigneDepute(d, null) { onDepute(d.id) }
    }
}
