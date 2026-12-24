package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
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

private val CADRE = RoundedCornerShape(16.dp)

/**
 * La loi expliquée, puis le vote. Auteurs, groupes, titre officiel, résultat, positions et débats n'apparaissent
 * qu'une fois le choix fait : ils influenceraient le vote.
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
) {
    val vote = choix != null
    val defilement = rememberScrollState()
    var bulletin by remember { mutableIntStateOf(0) }
    var montre by rememberSaveable { mutableStateOf(vote) }
    // Le vote ajoute auteurs et groupes plus haut dans la page : sans cela, le bulletin et le résultat sortiraient de l'écran.
    LaunchedEffect(vote) {
        if (vote != montre) {
            withFrameNanos {}
            withFrameNanos {} // la page a pris sa nouvelle hauteur
            defilement.scrollTo(bulletin)
            montre = vote
        }
    }
    Column(Modifier.fillMaxSize()) {
        Retour(onRetour)
        Column(
            Modifier.fillMaxSize().verticalScroll(defilement).padding(horizontal = 14.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Fiche(scrutin, loiTitre, vote, onTexte)
            Box(Modifier.onPlaced { bulletin = it.positionInParent().y.toInt() }) { Bulletin(choix, onVoter, onAnnuler) }
            if (vote) Resultats(scrutin, groupes, deputes, onDepute, onDebat)
        }
    }
}

/** La page dans un seul cadre : le résumé, les encadrés, les articles, les modifications, puis les arguments face à face. */
@Composable
private fun Fiche(scrutin: Scrutin, loiTitre: String, avecGroupes: Boolean, onTexte: () -> Unit) {
    val fiche = scrutin.fiche
    Column(
        Modifier.fillMaxWidth().clip(CADRE).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CADRE).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                fiche.titreSimple, Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 31.sp), fontWeight = FontWeight.Bold,
            )
            Text(
                "${dateCourte(scrutin.date)} · $loiTitre", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TexteFiche(fiche.resume)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Encadre("D’où vient cette loi", fiche.contexte)
            Encadre("Aujourd’hui", fiche.aujourdhui)
            Encadre("Si le pour gagne", fiche.siPour, VERT)
            Encadre("Si le contre gagne", fiche.siContre, ROUGE)
            Encadre("En chiffres", fiche.enChiffres)
        }
        Liste("Ce que dit la loi", fiche.articles) { article ->
            Accroche(article.accroche)
            TexteFiche(article.texte)
        }
        EnteteLien("Lire le texte de loi en entier", onTexte)
        Liste("Les changements demandés", fiche.modifications) { Changement(it, avecGroupes) }
        Liste("Les arguments, face à face", fiche.questions) { FaceAFace(it, avecGroupes) }
    }
}

/** Une partie de la page : ses éléments, séparés par un trait fin. */
@Composable
private fun <T> Liste(titre: String, elements: List<T>, contenu: @Composable (T) -> Unit) {
    if (elements.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
    if (m.raison.isNotBlank()) TexteFiche(m.raison)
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

/** Trois choix de même taille et de même couleur, pour n'en favoriser aucun ; le choix fait prend la sienne. */
@Composable
private fun Bulletin(choix: Choix?, onVoter: (Choix) -> Unit, onAnnuler: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(
        if (choix == null) "Et vous, que votez-vous ?" else "Votre vote (vous pouvez le changer)",
        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
    )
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
    if (choix != null) TextButton(onClick = onAnnuler, Modifier.align(Alignment.CenterHorizontally)) { Text("Annuler mon vote") }
}

/** Le résultat et l'hémicycle, puis le détail en menus déroulants fermés. */
@Composable
private fun Resultats(
    scrutin: Scrutin, groupes: Map<String, GroupeEntite>, deputes: List<VoteDepute>, onDepute: (String) -> Unit,
    onDebat: (Int) -> Unit,
) {
    val r = scrutin.resultat
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Intertitre("Résultat à l’Assemblée")
        Text(r.sort.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleLarge)
        BarreVoix(r.pour, r.contre, r.abstentions)
        if (deputes.isEmpty()) Text(voix(r.pour, r.contre, r.abstentions), style = MaterialTheme.typography.bodyLarge)
        else {
            Compteurs(r.pour, r.contre, r.abstentions, deputes.count { it.vote == null }, "Non-votant")
            Hemicycle(deputes, groupes, onDepute)
        }
    }
    Volet("Position des groupes") {
        // Les plus nombreux à voter d'abord ; ceux dont personne n'a voté à la fin.
        for (g in scrutin.groupes.sortedByDescending { it.pour + it.contre + it.abstentions }) {
            LigneGroupe(g, groupes[g.organeRef], deputes.filter { it.groupe == g.organeRef }, onDepute)
        }
    }
    // Les comptes rendus nomment élus et groupes, et donnent les résultats : seulement après le vote.
    if (scrutin.debats.isNotEmpty()) Volet("Tous les débats") {
        scrutin.debats.forEachIndexed { rang, d -> EnteteLien("${dateCourte(d.date)} · ${d.titre}") { onDebat(rang) } }
    }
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
        Modifier.fillMaxWidth().panneau(couleurChoix(choix)).clickable(enabled = membres.isNotEmpty()) { ouvert = !ouvert }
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
