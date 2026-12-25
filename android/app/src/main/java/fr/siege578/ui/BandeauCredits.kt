package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Le robot ne peut plus préparer les nouvelles lois. `depuis` : AAAA-MM-JJ. */
@Composable
fun BandeauCredits(depuis: String) = Column(
    Modifier.padding(horizontal = 12.dp).padding(top = 8.dp).fillMaxWidth()
        .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    val couleur = MaterialTheme.colorScheme.onErrorContainer
    Text("Le robot n’a plus de crédits depuis le ${dateCourte(depuis)}", color = couleur, style = MaterialTheme.typography.titleSmall)
    Text(
        "Les nouvelles lois sont en attente. Elles arriveront toutes après la recharge.",
        color = couleur, style = MaterialTheme.typography.bodySmall,
    )
}
