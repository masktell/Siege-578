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
import fr.siege578.donnees.AlerteRobot
import java.time.LocalDate

/** Le robot ne peut plus préparer les nouvelles lois : plus de crédits, ou limite de dépenses du mois ou du jour atteinte. */
@Composable
fun BandeauRobot(alerte: AlerteRobot) = Column(
    Modifier.padding(horizontal = 12.dp).padding(top = 8.dp).fillMaxWidth()
        .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
) {
    val couleur = MaterialTheme.colorScheme.onErrorContainer
    val depuis = dateCourte(alerte.depuis)
    val jour = LocalDate.parse(alerte.depuis)
    val reprise = when (alerte.type) {
        AlerteRobot.PLAFOND -> jour.plusMonths(1).withDayOfMonth(1)
        AlerteRobot.PLAFOND_JOUR -> jour.plusDays(1)
        else -> null
    }
    Text(
        when (alerte.type) {
            AlerteRobot.PLAFOND -> "Limite de dépenses du mois atteinte le $depuis"
            AlerteRobot.PLAFOND_JOUR -> "Limite de dépenses du jour atteinte le $depuis"
            else -> "Le robot n’a plus de crédits depuis le $depuis"
        },
        color = couleur, style = MaterialTheme.typography.titleSmall,
    )
    Text(
        if (reprise != null) {
            "Les nouvelles lois sont en attente. Elles arriveront à partir du ${dateCourte(reprise.toString())}."
        } else {
            "Les nouvelles lois sont en attente. Elles arriveront toutes après la recharge."
        },
        color = couleur, style = MaterialTheme.typography.bodySmall,
    )
}
