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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import fr.siege578.donnees.Transcription

/** Un compte rendu officiel : les passages qui parlent de cette loi, dans une réunion ou une séance. */
@Composable
fun EcranDebat(lecture: Lecture<Transcription>, titre: String, groupes: Map<String, GroupeEntite>, onRetour: () -> Unit, onReessayer: () -> Unit = {}) =
    Column(Modifier.fillMaxSize()) {
        Retour(onRetour)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val debat = (lecture as? Lecture.Pret)?.contenu
            Text(
                debat?.let { "${it.titre} · ${dateCourte(it.date)}" } ?: "Les débats", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            )
            Text(titre, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val debat = contenuLu(lecture, "Téléchargement des débats…", onReessayer) ?: return@Column
        val liste = remember(debat) { blocs(debat) }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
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

/** Le document lu en ligne ; nul tant qu'il n'est pas là, et l'attente ou l'échec s'affiche à sa place. */
@Composable
fun <T> contenuLu(lecture: Lecture<T>, attente: String, onReessayer: () -> Unit): T? {
    when (lecture) {
        Lecture.EnCours -> {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
            Text(
                attente, Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is Lecture.Echec -> {
            Text(lecture.raison, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
            TextButton(onReessayer, Modifier.padding(horizontal = 8.dp)) { Text("Réessayer") }
        }
        is Lecture.Pret -> return lecture.contenu
    }
    return null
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
