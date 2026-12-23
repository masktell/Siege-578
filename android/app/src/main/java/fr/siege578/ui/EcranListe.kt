package fr.siege578.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.siege578.donnees.Categorie
import fr.siege578.donnees.Scrutin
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
fun EcranListe(etat: EtatApp, aVoter: Boolean, onOuvrir: (String) -> Unit) {
    if (!etat.charge) return
    val visibles = etat.scrutins.filter { (it.uid in etat.votes) != aVoter }
    if (visibles.isEmpty()) {
        when {
            etat.enCours -> Vide("Recherche des votes…")
            etat.lois.isEmpty() -> Vide("Aucun vote pour le moment. Touchez la flèche ronde, en haut, pour choisir les jours à importer.")
            aVoter -> Vide("Vous avez voté partout. Retrouvez vos votes dans « Votés ».")
            else -> Vide("Vous n’avez pas encore voté. Les textes vous attendent dans « À voter ».")
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        var tri by rememberSaveable { mutableIntStateOf(0) }
        Onglets(listOf("Par date", "Par catégorie"), tri) { tri = it }
        // Chaque rangement a sa position : sinon le camembert resterait caché au-dessus de la liste.
        key(tri) { Votes(visibles, etat, parCategorie = tri == 1, legende = !aVoter, onOuvrir) }
    }
}

/** Du plus récent au plus ancien, d'un seul tenant ou dans chaque catégorie. */
@Composable
private fun Votes(
    scrutins: List<Scrutin>, etat: EtatApp, parCategorie: Boolean, legende: Boolean, onOuvrir: (String) -> Unit,
) {
    val categories = remember(scrutins) { scrutins.groupBy { Categorie.deCode(it.categorie) }.toSortedMap() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (parCategorie) item(key = "camembert") {
            Camembert(categories.mapValues { it.value.size }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (legende) item(key = "legende") { Legende(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
        if (!parCategorie) votes(scrutins, etat, onOuvrir)
        else for ((categorie, votes) in categories) {
            item(key = "categorie-${categorie.name}") {
                Row(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarqueCategorie(categorie)
                    Text(categorie.libelle, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                }
            }
            votes(votes, etat, onOuvrir)
        }
    }
}

private fun LazyListScope.votes(scrutins: List<Scrutin>, etat: EtatApp, onOuvrir: (String) -> Unit) =
    items(scrutins, key = { it.uid }) { s ->
        CarteVote(s.fiche.titreSimple, s.date, etat.votes[s.uid], "À voter") { onOuvrir(s.uid) }
    }

@Composable
fun Vide(texte: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(texte, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
