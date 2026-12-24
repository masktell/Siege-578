package fr.siege578.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.siege578.domaine.Bloc
import fr.siege578.domaine.blocs
import fr.siege578.domaine.duree
import fr.siege578.domaine.reactions
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.Transcription

private typealias Lecteur = @Composable (String, Saut, Boolean, (Boolean) -> Unit, Modifier) -> Unit

/**
 * Un compte rendu officiel : les passages qui parlent de cette loi, dans une réunion ou une séance.
 * Une séance filmée a sa vidéo en haut ; téléphone couché, la vidéo prend tout l'écran.
 */
@Composable
fun EcranDebat(
    lecture: Lecture<Transcription>, titre: String, groupes: Map<String, GroupeEntite>, onRetour: () -> Unit,
    lecteur: Lecteur = { adresse, saut, plein, onPlein, modifier -> LecteurVideo(adresse, saut, plein, onPlein, modifier) },
    onReessayer: () -> Unit = {},
) {
    val debat = (lecture as? Lecture.Pret)?.contenu
    val liste = remember(debat) { debat?.let(::blocs).orEmpty() }
    val debut = remember(liste) { liste.firstNotNullOfOrNull { (it as? Bloc.Intervention)?.debut } }
    val video = debat?.video?.takeIf { debut != null }
    val defilement = rememberLazyListState()
    var saut by remember(video) { mutableStateOf<Saut?>(null) }

    val activite = LocalActivity.current
    val couche = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val demande = saut
    val pleinEcran = demande != null && couche
    fun coucher(oui: Boolean) {
        activite?.requestedOrientation =
            if (oui) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    DisposableEffect(activite) {
        onDispose { activite?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    DisposableEffect(activite, pleinEcran) {
        val barres = activite?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (pleinEcran) {
            barres?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            barres?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (pleinEcran) barres?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(pleinEcran) { coucher(false) }

    Column(Modifier.fillMaxSize()) {
        if (!pleinEcran) {
            Retour(onRetour)
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    debat?.let { "${it.titre} · ${dateCourte(it.date)}" } ?: "Les débats", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                )
                Text(titre, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (video != null && debut != null) {
                    if (demande == null) OutlinedButton({ saut = Saut(debut) }, Modifier.fillMaxWidth()) { Text("▶ Voir la vidéo de ce débat") }
                    else TextButton({ saut = null }) { Text("Fermer la vidéo") }
                }
            }
        }
        if (video != null && demande != null) {
            lecteur(video, demande, pleinEcran, ::coucher, if (pleinEcran) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16 / 9f))
        }
        if (pleinEcran) return@Column
        contenuLu(lecture, "Téléchargement des débats…", onReessayer) ?: return@Column
        LazyColumn(
            Modifier.fillMaxSize(), defilement,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(liste, key = { it.place }) { bloc ->
                when (bloc) {
                    is Bloc.Titre -> LigneTitre(bloc)
                    is Bloc.Note -> LigneNote(bloc)
                    is Bloc.Intervention -> {
                        val instant = bloc.debut?.takeIf { video != null }
                        LigneIntervention(bloc, groupes[bloc.orateur.groupe], instant) { saut = Saut(it) }
                    }
                }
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

/** L'orateur, à la couleur de son groupe, puis ce qu'il dit. `instant` : la seconde de la vidéo où il commence. */
@Composable
private fun LigneIntervention(bloc: Bloc.Intervention, groupe: GroupeEntite?, instant: Int?, onVideo: (Int) -> Unit) = Column(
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
        if (instant != null) Text(
            "▶ ${duree(instant)}",
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Voir la vidéo à cet instant") { onVideo(instant) }
                .padding(horizontal = 8.dp, vertical = 14.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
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
