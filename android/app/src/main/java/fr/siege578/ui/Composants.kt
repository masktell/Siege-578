package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.siege578.donnees.Choix
import fr.siege578.donnees.GroupeEntite

val FORME = RoundedCornerShape(8.dp)

/** Panneau à trait fin. Une teinte le colore légèrement et marque son bord gauche. */
@Composable
fun Modifier.panneau(teinte: Color? = null): Modifier {
    val fond = MaterialTheme.colorScheme.surfaceContainer
    val trait = MaterialTheme.colorScheme.outlineVariant
    return clip(FORME)
        .background(teinte?.copy(alpha = 0.16f)?.compositeOver(fond) ?: fond)
        .border(1.dp, teinte?.copy(alpha = 0.45f) ?: trait, FORME)
        .drawBehind { if (teinte != null) drawRect(teinte, size = Size(4.dp.toPx(), size.height)) }
}

/** Intitulé et date ; la couleur dit le vote, la description le dit aux lecteurs d'écran. */
@Composable
fun CarteVote(
    titre: String, date: String, choix: Choix?, sansChoix: String, libelleAbstention: String = Choix.ABSTENTION.libelle, onClic: () -> Unit,
) = Row(
    Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth()
        .panneau(choix?.let(::couleurChoix)).clickable(onClick = onClic)
        .semantics(mergeDescendants = true) { stateDescription = if (choix == Choix.ABSTENTION) libelleAbstention else choix?.libelle ?: sansChoix }
        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(titre, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Text(
        dateCourte(date), Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium,
        fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Ligne qui ouvre ou ferme un menu déroulant. */
@Composable
fun EnteteVolet(titre: String, nombre: Int?, ouvert: Boolean, modifier: Modifier = Modifier, onClic: () -> Unit) = Row(
    modifier.fillMaxWidth().panneau().clickable(role = Role.Button, onClick = onClic)
        .semantics(mergeDescendants = true) { stateDescription = if (ouvert) "Ouvert" else "Fermé" }
        .padding(horizontal = 16.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(titre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (nombre != null) Text("$nombre", style = MaterialTheme.typography.titleSmall, fontFamily = CHIFFRES)
    Chevron(ouvert)
}

/** Ligne qui ouvre une autre page. */
@Composable
fun EnteteLien(titre: String, onClic: () -> Unit) = Row(
    Modifier.fillMaxWidth().panneau().clickable(role = Role.Button, onClick = onClic).padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(titre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text("→", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun Chevron(ouvert: Boolean) = Text(
    "›", Modifier.rotate(if (ouvert) 90f else 0f).clearAndSetSemantics {},
    style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
)

@Composable
fun Volet(titre: String, contenu: @Composable ColumnScope.() -> Unit) {
    var ouvert by rememberSaveable(titre) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EnteteVolet(titre, null, ouvert) { ouvert = !ouvert }
        if (ouvert) contenu()
    }
}

@Composable
fun Legende(modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    for (choix in Choix.entries) Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(couleurChoix(choix)))
        Text(choix.libelle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Dans les statistiques, tout cela compte ensemble. */
const val ABSTENTION_OU_NON_VOTE = "Abstention / non-vote"
const val ABSTENTION_NON_VOTE_OU_EGALITE = "Abstention / non-vote / égalité"

/** Pour, contre, abstention, et ce qui reste s'il y en a. */
@Composable
fun Compteurs(pour: Int, contre: Int, abstentions: Int, sans: Int, libelleSans: String, libelleAbstention: String = Choix.ABSTENTION.libelle) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    for ((nombre, libelle, choix) in listOfNotNull(
        Triple(pour, "Pour", Choix.POUR), Triple(contre, "Contre", Choix.CONTRE),
        Triple(abstentions, libelleAbstention, Choix.ABSTENTION), Triple(sans, libelleSans, null).takeIf { sans > 0 },
    )) Column(
        Modifier.weight(1f).fillMaxHeight().clip(FORME).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, couleurChoix(choix).copy(alpha = 0.6f), FORME)
            .clearAndSetSemantics { contentDescription = "$libelle : $nombre" }.padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$nombre", style = MaterialTheme.typography.titleLarge, fontFamily = CHIFFRES,
            color = choix?.let(::couleurChoix) ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            libelle, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, maxLines = 2, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Couleur du groupe, avec un contour pour rester visible quand elle est proche du fond. */
@Composable
fun Pastille(groupe: GroupeEntite?) = Box(
    Modifier.size(12.dp).clip(CircleShape).background(couleurGroupe(groupe?.couleur))
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
)

@Composable
fun Retour(onRetour: () -> Unit) = TextButton(onClick = onRetour, Modifier.padding(start = 4.dp)) { Text("‹ Retour") }
