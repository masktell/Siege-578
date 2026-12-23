package fr.siege578.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.Bloc
import fr.siege578.domaine.blocs
import fr.siege578.domaine.reactions
import fr.siege578.donnees.GroupeEntite

private val VUES = listOf("Ce vote", "Toute la séance")

/** Le compte rendu officiel : d'abord le débat de ce vote, et la séance entière si on la demande. */
@Composable
fun EcranDebat(
    lecture: LectureDebat, titre: String, groupes: Map<String, GroupeEntite>, onRetour: () -> Unit, onReessayer: () -> Unit = {},
) = Column(Modifier.fillMaxSize()) {
    Retour(onRetour)
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Le débat", Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
        )
        Text(titre, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val debat = when (lecture) {
        LectureDebat.EnCours -> {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
            Text(
                "Téléchargement du débat…", Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        is LectureDebat.Echec -> {
            Text(lecture.raison, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
            TextButton(onReessayer, Modifier.padding(horizontal = 8.dp)) { Text("Réessayer") }
            return@Column
        }
        is LectureDebat.Pret -> lecture.debat
    }
    var vue by rememberSaveable { mutableIntStateOf(0) }
    if (debat.passage != null) Onglets(VUES, vue) { vue = it }
    else Text(
        "La place exacte du débat de ce vote n’a pas été retrouvée : voici la séance entière.",
        Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val entiere = vue == 1 || debat.passage == null
    val liste = remember(debat, entiere) { if (entiere) blocs(debat.seance) else blocs(debat.seance, debat.passage!!) }
    // Chaque vue garde sa position. La séance s'ouvre là où commence le débat de ce vote.
    key(entiere) {
        val depart = if (entiere && debat.passage != null) liste.indexOfLast { it.place <= debat.passage.first }.coerceAtLeast(0) else 0
        LazyColumn(
            Modifier.fillMaxSize(), rememberLazyListState(depart),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(liste, key = { it.place }) { bloc ->
                when (bloc) {
                    is Bloc.Titre -> LigneTitre(bloc)
                    is Bloc.Note -> LigneNote(bloc)
                    is Bloc.Intervention -> LigneIntervention(bloc, groupes[bloc.orateur.groupe])
                }
            }
        }
    }
}

@Composable
private fun LigneTitre(bloc: Bloc.Titre) = Text(
    bloc.texte, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
    style = if (bloc.niveau <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
)

/** Une note au milieu de la page, verte ou rouge quand elle annonce un résultat. */
@Composable
private fun LigneNote(bloc: Bloc.Note) = Text(
    bloc.texte, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, fontStyle = FontStyle.Italic,
    fontWeight = if (bloc.adopte != null) FontWeight.SemiBold else null,
    color = when (bloc.adopte) {
        true -> VERT
        false -> ROUGE
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    },
)

/** L'orateur, à la couleur de son groupe, puis ce qu'il dit. */
@Composable
private fun LigneIntervention(bloc: Bloc.Intervention, groupe: GroupeEntite?) = Column(
    Modifier.fillMaxWidth().panneau(groupe?.let { couleurGroupe(it.couleur) })
        .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (groupe != null) Pastille(groupe)
        Text(
            bloc.orateur.nom, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            color = if (groupe != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (groupe != null) Text(
            groupe.sigle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val discret = MaterialTheme.colorScheme.onSurfaceVariant
    for (paragraphe in bloc.paragraphes) {
        Text(remember(paragraphe, discret) { avecReactions(paragraphe, discret) }, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Les réactions de la salle sont en italique et en retrait, pour ne pas les mêler aux propos. */
private fun avecReactions(texte: String, couleur: Color): AnnotatedString = buildAnnotatedString {
    append(texte)
    for (r in reactions(texte)) addStyle(SpanStyle(color = couleur, fontStyle = FontStyle.Italic), r.first, r.last + 1)
}
