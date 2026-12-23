package fr.siege578.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.AccordCategorie
import fr.siege578.donnees.Categorie
import kotlin.math.roundToInt

@Composable
fun MarqueCategorie(categorie: Categorie) =
    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(couleurCategorie(categorie)))

/** Part de chaque catégorie. La légende porte les noms et les nombres : la couleur ne fait que les relier. */
@Composable
fun Camembert(nombres: Map<Categorie, Int>, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().panneau().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val total = nombres.values.sum()
    val fond = MaterialTheme.colorScheme.surfaceContainer
    Canvas(Modifier.size(190.dp).clearAndSetSemantics {}) {
        var depart = -90f
        for ((categorie, n) in nombres) {
            val angle = 360f * n / total
            drawArc(couleurCategorie(categorie), depart, angle, useCenter = true)
            if (nombres.size > 1) drawArc(fond, depart, angle, useCenter = true, style = Stroke(2.dp.toPx()))
            depart += angle
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((categorie, n) in nombres) Row(
            Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            MarqueCategorie(categorie)
            Text(categorie.libelle, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                "$n · ${(100f * n / total).roundToInt()}\u00A0%",
                style = MaterialTheme.typography.bodyMedium, fontFamily = CHIFFRES,
            )
        }
    }
}

/** Dans chaque catégorie, les votes identiques et différents de ceux de l'utilisateur. */
@Composable
fun AccordsParCategorie(accords: List<AccordCategorie>) = Column(
    Modifier.fillMaxWidth().panneau().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text("Vos votes communs par catégorie", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    for ((categorie, identiques, differents) in accords) Column(
        Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            MarqueCategorie(categorie)
            Text(categorie.libelle, style = MaterialTheme.typography.bodyMedium)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(ETEINT)) {
            Box(
                Modifier.fillMaxWidth(identiques.toFloat() / (identiques + differents)).height(6.dp)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Text(
            "$identiques identique${if (identiques > 1) "s" else ""}, $differents différent${if (differents > 1) "s" else ""}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
