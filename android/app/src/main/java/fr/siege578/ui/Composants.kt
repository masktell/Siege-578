package fr.siege578.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.siege578.R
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

/** Vrai quand la salle des séances est derrière la page. */
val LocalSalle = staticCompositionLocalOf { false }

/** Une ombre douce à la couleur du fond derrière un texte posé sur la salle ; elle déborde du texte sans le déplacer. */
@Composable
fun Modifier.surSalle(): Modifier {
    if (!LocalSalle.current) return this
    val fond = MaterialTheme.colorScheme.background.copy(alpha = OMBRE)
    return drawWithCache {
        val flou = 6.dp.toPx()
        val ombre = Paint().apply {
            isAntiAlias = true
            color = fond.toArgb()
            maskFilter = BlurMaskFilter(flou, BlurMaskFilter.Blur.NORMAL)
        }
        val (x, y) = 9.dp.toPx() to 5.dp.toPx()
        onDrawBehind {
            drawIntoCanvas { it.nativeCanvas.drawRoundRect(-x, -y, size.width + x, size.height + y, x, x, ombre) }
        }
    }
}

/** La même ombre derrière le titre de la page et la barre d'état, fondue sous le titre. */
@Composable
fun Modifier.hautSurSalle(): Modifier {
    if (!LocalSalle.current) return this
    val fond = MaterialTheme.colorScheme.background
    val haut = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    return drawBehind {
        val bas = size.height + 24.dp.toPx()
        val ombre = Brush.verticalGradient(
            0f to fond.copy(alpha = OMBRE), (haut + size.height * 0.8f) / (haut + bas) to fond.copy(alpha = OMBRE), 1f to fond.copy(alpha = 0f),
            startY = -haut, endY = bas,
        )
        drawRect(ombre, Offset(0f, -haut), Size(size.width, haut + bas))
    }
}

/** Intitulé et date, à droite, ou dessous avec une précision ; la couleur dit le vote, la description le dit aux lecteurs d'écran. */
@Composable
fun CarteVote(
    titre: String, date: String, choix: Choix?, sansChoix: String, libelleAbstention: String = Choix.ABSTENTION.libelle,
    precision: String? = null, action: (@Composable () -> Unit)? = null, onClic: () -> Unit,
) = Row(
    Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth()
        .panneau(choix?.let(::couleurChoix)).clickable(onClick = onClic)
        .semantics(mergeDescendants = true) { stateDescription = if (choix == Choix.ABSTENTION) libelleAbstention else choix?.libelle ?: sansChoix }
        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titre, style = MaterialTheme.typography.bodyLarge)
        if (precision != null) Text(
            "${dateCourte(date)} · $precision", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (precision == null) Text(
        dateCourte(date), Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium,
        fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    action?.invoke()
}

/** Étoile pleine : la loi est dans les favoris. */
@Composable
fun Etoile(favori: Boolean, onChanger: (Boolean) -> Unit) = IconToggleButton(favori, onChanger, Modifier.size(48.dp)) {
    Icon(
        painterResource(if (favori) R.drawable.icone_etoile_pleine else R.drawable.icone_etoile), "Favori", Modifier.size(24.dp),
        tint = if (favori) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Ligne qui ouvre ou ferme un menu déroulant. */
@Composable
fun EnteteVolet(titre: String, nombre: Int?, ouvert: Boolean, modifier: Modifier = Modifier, onClic: () -> Unit) = Row(
    modifier.fillMaxWidth().panneau().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClic)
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
    Modifier.fillMaxWidth().panneau().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClic).padding(horizontal = 16.dp, vertical = 14.dp),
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

/** Bouton d'une rangée où un seul est choisi. Serré, il laisse la place à quatre boutons sur la largeur. */
@Composable
fun Puce(nom: String, choisie: Boolean, modifier: Modifier = Modifier, serre: Boolean = false, onClic: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clip(CircleShape)
        .background(if (choisie) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .border(1.dp, if (choisie) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
        .selectable(choisie, role = Role.Tab, onClick = onClic).padding(horizontal = if (serre) 9.dp else 14.dp),
    contentAlignment = Alignment.Center,
) {
    Text(
        nom, style = MaterialTheme.typography.labelLarge, fontSize = if (serre) 13.sp else TextUnit.Unspecified, maxLines = 1,
        color = if (choisie) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    )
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

/** Des nombres côte à côte, chacun avec son libellé, à la couleur du choix s'il y en a un. */
@Composable
fun Compteurs(cases: List<Triple<Int, String, Choix?>>) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    for ((nombre, libelle, choix) in cases) Column(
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

/** Retour à la page d'avant, puis le titre de celle-ci, et une action à droite. */
@Composable
fun Retour(onRetour: () -> Unit, titre: String? = null, action: (@Composable () -> Unit)? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
    TextButton(onClick = onRetour, Modifier.padding(start = 4.dp).heightIn(min = 48.dp)) { Text("‹ Retour") }
    if (titre != null) Text(
        titre, Modifier.weight(1f).padding(start = 4.dp, end = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleSmall,
    )
    if (action != null) {
        if (titre == null) Spacer(Modifier.weight(1f))
        action()
    }
}
