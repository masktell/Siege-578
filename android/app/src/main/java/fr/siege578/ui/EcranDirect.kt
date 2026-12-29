package fr.siege578.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.siege578.donnees.Diffusion
import fr.siege578.donnees.Direct
import fr.siege578.donnees.Seance
import java.time.format.DateTimeFormatter
import java.util.Locale

private typealias LecteurDirect = @Composable (String, Boolean, (Boolean) -> Unit, Modifier) -> Unit

/** Ce que l'Assemblée filme en ce moment, puis ce qu'elle annonce. */
@Composable
fun EcranDirect(lecture: Lecture<Direct>, onRegarder: (Int) -> Unit, onReessayer: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val direct = contenuLu(lecture, "Recherche des directs…", onReessayer) ?: return@Column
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (direct.enCours.isEmpty()) Carte {
            Titre("Pas de direct en ce moment")
            Discret("L’Assemblée ne filme aucune séance ni réunion. Dès qu’un direct commence, il apparaît ici.")
        } else {
            Section("En direct maintenant")
            for (d in direct.enCours) Carte(ROUGE) {
                Text("● EN DIRECT", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ROUGE)
                Titre(d.nom)
                Text(d.titre ?: d.sujets.firstOrNull() ?: "Le sujet n’est pas annoncé.", style = MaterialTheme.typography.bodyMedium)
                Button({ onRegarder(d.flux) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("▶ Regarder") }
            }
        }
        if (direct.aVenir.isNotEmpty()) {
            Section("Plus tard aujourd’hui")
            for (d in direct.aVenir) Annonce("${d.heure} · ${d.nom}", d.sujets)
        }
        if (direct.prochaines.isNotEmpty()) {
            Section("Prochaine séance dans l’hémicycle")
            for (s in direct.prochaines) Annonce(quand(s), s.sujets)
        }
    }
}

private val JOUR = DateTimeFormatter.ofPattern("EEEE dd/MM/yy", Locale.FRENCH)

private fun quand(s: Seance) = JOUR.format(s.date).replaceFirstChar { it.uppercase() } + " à %d h %02d".format(s.heure.hour, s.heure.minute)

@Composable
private fun Annonce(titre: String, sujets: List<String>) = Carte {
    Text(titre, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Sujets(sujets.take(SUJETS_MONTRES))
    if (sujets.size > SUJETS_MONTRES) Discret("Et ${sujets.size - SUJETS_MONTRES} autre" + if (sujets.size > SUJETS_MONTRES + 1) "s sujets." else " sujet.")
}

private const val SUJETS_MONTRES = 3

/** Un direct : la vidéo en haut, puis de quoi on parle. Téléphone couché, la vidéo prend tout l'écran. */
@Composable
fun EcranDiffusion(
    flux: Int, lecture: Lecture<Direct>, onRetour: () -> Unit, onReessayer: () -> Unit,
    lecteur: LecteurDirect = { adresse, plein, onPlein, modifier -> LecteurVideo(adresse, null, plein, onPlein, modifier) },
) {
    val actuelle = (lecture as? Lecture.Pret)?.contenu?.enCours?.find { it.flux == flux }
    // La vidéo déjà ouverte reste là quand le direct vient de finir : les dernières secondes sont encore à voir.
    var vue by remember { mutableStateOf<Diffusion?>(null) }
    if (actuelle != null && actuelle != vue) vue = actuelle
    val diffusion = vue
    val ecran = pleinEcran(diffusion != null)
    Column(Modifier.fillMaxSize()) {
        if (!ecran.actif) Retour(onRetour, "Direct")
        if (diffusion != null) {
            lecteur(diffusion.video, ecran.actif, ecran.coucher, if (ecran.actif) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16 / 9f))
        }
        if (ecran.actif) return@Column
        if (diffusion == null) {
            contenuLu(lecture, "Recherche du direct…", onReessayer) ?: return@Column
            Text("Ce direct est terminé.", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (actuelle == null && lecture is Lecture.Pret) Text(
                "Ce direct vient de se terminer.", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            )
            Titre(diffusion.nom)
            diffusion.titre?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            diffusion.heure?.let { heure -> Discret("Prévu " + diffusion.date?.let { "le ${dateCourte(it.toString())} " }.orEmpty() + "à $heure") }
            if (diffusion.sujets.isNotEmpty()) {
                Section("Au programme")
                Sujets(diffusion.sujets)
            }
        }
    }
}

@Composable
private fun Carte(teinte: Color? = null, contenu: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().panneau(teinte).padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = contenu,
)

@Composable
private fun Section(texte: String) = Text(
    texte, Modifier.padding(start = 4.dp, top = 8.dp).surSalle().semantics { heading() },
    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
)

@Composable
private fun Titre(texte: String) = Text(texte, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Discret(texte: String) =
    Text(texte, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Sujets(sujets: List<String>) {
    for (sujet in sujets) Text("• $sujet", style = MaterialTheme.typography.bodyMedium)
}
