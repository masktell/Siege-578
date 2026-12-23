package fr.siege578.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yy", Locale.FRENCH)

/** JJ/MM/AA. */
fun dateCourte(date: String): String = try {
    LocalDate.parse(date).format(DATE)
} catch (_: DateTimeParseException) {
    date
}

@Composable
fun EcranListe(etat: EtatApp, aVoter: Boolean, onOuvrir: (String) -> Unit, onParametres: () -> Unit) {
    if (!etat.charge) return
    val lois = etat.lois
        .map { loi -> loi.copy(scrutins = loi.scrutins.filter { !aVoter || it.uid !in etat.votes }) }
        .filter { it.scrutins.isNotEmpty() }
    if (lois.isEmpty()) {
        when {
            !etat.lienPresent -> Vide(
                "Pour recevoir les fiches de vote, collez le lien d’accès au dossier pCloud dans les paramètres.",
                "Ouvrir les paramètres", onParametres,
            )
            etat.enCours -> Vide("Téléchargement des fiches…")
            etat.lois.isEmpty() -> Vide("Aucune fiche pour le moment. Touchez « Actualiser » pour réessayer.")
            else -> Vide("Vous avez voté partout. Retrouvez vos votes dans « Tous ».")
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (!aVoter) item(key = "legende") { Legende(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
        for (loi in lois) {
            item(key = "loi-${loi.id}") {
                Text(
                    loi.titre,
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(loi.scrutins, key = { it.uid }) { scrutin ->
                CarteVote(scrutin.fiche.titreSimple, scrutin.date, etat.votes[scrutin.uid], "À voter") { onOuvrir(scrutin.uid) }
            }
        }
    }
}

@Composable
fun Vide(texte: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(texte, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}
