package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private val MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

private fun nombreDeVotes(n: Int) = if (n > 1) "$n votes" else "$n vote"

/** Semaines du mois, du lundi au dimanche ; nul pour une case hors du mois. */
fun semaines(mois: YearMonth): List<List<LocalDate?>> {
    val vides = List<LocalDate?>(mois.atDay(1).dayOfWeek.value - 1) { null }
    return (vides + (1..mois.lengthOfMonth()).map(mois::atDay)).chunked(7).map { it + List(7 - it.size) { null } }
}

/** Jours qui ont des votes pas encore importés : on en coche, puis on importe. */
@Composable
fun EcranCalendrier(etat: EtatApp, onRetour: () -> Unit, onImporter: (Set<String>) -> Unit) = Column(Modifier.fillMaxSize()) {
    var choisis by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Retour(onRetour)
    val jours = etat.attente.orEmpty().mapNotNull { (jour, n) ->
        try {
            LocalDate.parse(jour) to n
        } catch (_: DateTimeParseException) {
            null
        }
    }.toMap()
    if (jours.isEmpty()) {
        Vide(
            when {
                etat.enCours -> "Recherche des nouveaux votes…"
                etat.attente == null -> "Les nouveaux votes n’ont pas pu être cherchés. Revenez en arrière, puis touchez la flèche ronde, en haut."
                else -> "Tout est à jour : aucun nouveau vote à importer."
            },
        )
        return@Column
    }
    val valides = choisis.filter { LocalDate.parse(it) in jours }
    LazyColumn(
        Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Nouveaux votes", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Le chiffre donne le nombre de votes pas encore dans l’application. Touchez les jours à importer.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(jours.keys.map(YearMonth::from).distinct().sortedDescending(), key = { it.toString() }) { mois ->
            Mois(mois, jours, valides.toSet()) { jour ->
                choisis = if (jour in valides) valides - jour else valides + jour
            }
        }
    }
    val total = valides.sumOf { jours.getValue(LocalDate.parse(it)) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val tout = valides.size == jours.size
        TextButton({ choisis = if (tout) emptyList() else jours.keys.map { it.toString() } }) {
            Text(if (tout) "Tout enlever" else "Tout choisir")
        }
        Button({ onImporter(valides.toSet()) }, Modifier.weight(1f), enabled = total > 0 && !etat.enCours) {
            Text(if (total > 0) "Importer ${nombreDeVotes(total)}" else "Importer")
        }
    }
}

@Composable
private fun Mois(mois: YearMonth, jours: Map<LocalDate, Int>, choisis: Set<String>, onChoisir: (String) -> Unit) = Column(
    Modifier.fillMaxWidth().panneau().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(
        mois.format(MOIS).replaceFirstChar { it.titlecase(Locale.FRENCH) }, Modifier.padding(start = 4.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (lettre in listOf("L", "M", "M", "J", "V", "S", "D")) Text(
            lettre, Modifier.weight(1f), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    for (semaine in semaines(mois)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (jour in semaine) Box(Modifier.weight(1f).height(52.dp)) {
            if (jour != null) Jour(jour, jours[jour] ?: 0, jour.toString() in choisis) { onChoisir(jour.toString()) }
        }
    }
}

@Composable
private fun Jour(jour: LocalDate, nombre: Int, choisi: Boolean, onChoisir: () -> Unit) {
    val couleurs = MaterialTheme.colorScheme
    val actif = nombre > 0
    val encre = when {
        choisi -> Color(0xFF05231A)
        actif -> couleurs.onSurface
        else -> couleurs.onSurfaceVariant.copy(alpha = 0.45f)
    }
    Column(
        Modifier.fillMaxSize().clip(FORME)
            .then(
                if (!actif) Modifier.clearAndSetSemantics {}
                else Modifier
                    .background(if (choisi) VERT else couleurs.primaryContainer)
                    .border(1.dp, if (choisi) VERT else couleurs.primary.copy(alpha = 0.6f), FORME)
                    .toggleable(choisi, role = Role.Checkbox) { onChoisir() }
                    .semantics { contentDescription = "${dateCourte(jour.toString())} : ${nombreDeVotes(nombre)}" },
            ),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("${jour.dayOfMonth}", style = MaterialTheme.typography.labelSmall, color = encre)
        if (actif) Text(
            "$nombre", style = MaterialTheme.typography.titleMedium, fontFamily = CHIFFRES, fontWeight = FontWeight.Bold,
            color = if (choisi) encre else couleurs.primary,
        )
    }
}
