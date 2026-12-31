package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.correspond
import fr.siege578.donnees.Fiche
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

private fun lois(n: Int) = if (n > 1) "$n lois" else "$n loi"

/** « 2 nouvelles lois », « 1 nouvelle loi ». */
fun nouvellesLois(n: Int) = if (n > 1) "$n nouvelles lois" else "$n nouvelle loi"

private val VITESSE = 200 // mots par minute
private val BLANCS = Regex("\\s+")

/** Temps de lecture de la page avant le vote, en minutes. */
fun minutesDeLecture(fiche: Fiche): Int {
    val textes = with(fiche) { listOf(titreSimple, resume, contexte, enChiffres, aujourdhui, siPour, siContre) } +
        fiche.articles.flatMap { listOf(it.accroche, it.texte) } +
        fiche.modifications.flatMap { listOf(it.accroche, it.texte) } +
        fiche.questions.flatMap { listOf(it.question, it.oui.texte, it.non.texte) }
    val mots = textes.sumOf { t -> t.split(BLANCS).count { it.isNotEmpty() } }
    return ((mots + VITESSE / 2) / VITESSE).coerceAtLeast(1)
}

/** Les lois sans vote ; les nouvelles se proposent en haut. */
@Composable
fun EcranAVoter(
    etat: EtatApp, onOuvrir: (String) -> Unit, onAjouter: () -> Unit = {}, onChoisirJours: () -> Unit = {}, onReessayer: () -> Unit = {},
    onBilan: () -> Unit = {},
) {
    if (!etat.charge) return
    val reste = etat.aVoter
    if (reste.isEmpty()) return when {
        etat.enCours -> Vide("Recherche des lois…")
        etat.nouveaux > 0 && etat.lois.isEmpty() -> Vide(
            "${lois(etat.nouveaux)} à découvrir. Lisez, puis votez comme si vous étiez député.",
            "Tout ajouter" to onAjouter, "Choisir par date" to onChoisirJours,
        )
        etat.nouveaux > 0 -> Vide("${nouvellesLois(etat.nouveaux)} à découvrir.", "Ajouter" to onAjouter)
        etat.lois.isNotEmpty() -> Vide("Vous avez voté partout !", "Voir mon bilan" to onBilan)
        etat.attente == null -> Vide("Les lois n’ont pas pu être cherchées. Vérifiez la connexion.", "Réessayer" to onReessayer)
        else -> Vide("Aucune loi pour le moment.")
    }
    Lois(reste, { "${minutesDeLecture(it.fiche)} min de lecture" }, etat, onOuvrir) {
        if (etat.nouveaux > 0) Nouveautes(etat.nouveaux, !etat.enCours, onAjouter)
        Text(
            if (reste.size > 1) "${reste.size} lois vous attendent" else "1 loi vous attend",
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).surSalle().semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        )
        Text(
            "Lisez, puis votez comme si vous étiez député.", Modifier.padding(horizontal = 20.dp).surSalle(),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

/** Les lois où l'utilisateur a voté, avec une recherche par titre ou par date ; une étoile met chacune dans ses favoris, ou l'en retire. */
@Composable
fun EcranVotes(etat: EtatApp, onOuvrir: (String) -> Unit, onFavori: (String, Boolean) -> Unit = { _, _ -> }, onVoter: () -> Unit = {}) {
    if (!etat.charge) return
    val faits = etat.scrutins.filter { it.uid in etat.votes }
    if (faits.isEmpty()) return Vide("Vous n’avez pas encore voté.", "Voir les lois à voter" to onVoter)
    var saisie by rememberSaveable { mutableStateOf("") }
    val trouves = remember(etat.lois, etat.votes, saisie) {
        if (saisie.isBlank()) faits
        else faits.filter { correspond(it, etat.scrutin(it.uid)?.first?.titre.orEmpty(), dateCourte(it.date), saisie) }
    }
    Column(Modifier.fillMaxSize()) {
        ChampRecherche(saisie, "Rechercher dans vos votes") { saisie = it }
        Lois(trouves, { "Votre vote : ${etat.votes.getValue(it.uid).libelle.lowercase()}" }, etat, onOuvrir, onFavori) {
            if (trouves.isEmpty()) Text(
                "Aucun vote trouvé.", Modifier.padding(horizontal = 16.dp).surSalle(), color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun Nouveautes(nombre: Int, actif: Boolean, onAjouter: () -> Unit) = Row(
    Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(FORME)
        .background(MaterialTheme.colorScheme.primaryContainer).border(1.dp, MaterialTheme.colorScheme.primary, FORME)
        .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        nouvellesLois(nombre), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    Button(onAjouter, Modifier.heightIn(min = 48.dp), enabled = actif) { Text("Ajouter") }
}

private const val FAVORIS = "favoris"

/**
 * Rangées par catégorie, de la plus récente à la plus ancienne dans chacune ; une rangée de boutons n'en montre qu'une,
 * ou les favoris. `onFavori` nul : pas d'étoile.
 */
@Composable
private fun Lois(
    scrutins: List<Scrutin>, precision: (Scrutin) -> String, etat: EtatApp, onOuvrir: (String) -> Unit,
    onFavori: ((String, Boolean) -> Unit)? = null, entete: @Composable () -> Unit,
) {
    val categories = remember(scrutins) { parCategorie(scrutins) }
    var filtre by rememberSaveable { mutableStateOf<String?>(null) }
    val favoris = if (onFavori == null) 0 else scrutins.count { it.uid in etat.favoris }
    val seulsFavoris = filtre == FAVORIS && favoris > 0
    val choisie = categories.keys.find { it.name == filtre } // une catégorie vidée laisse revenir toutes les autres
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "entete") { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { entete() } }
        if (categories.size > 1 || favoris > 0) item(key = "filtres") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Puce("Toutes ${scrutins.size}", choisie == null && !seulsFavoris) { filtre = null }
                if (favoris > 0) Puce("Favoris $favoris", seulsFavoris) { filtre = FAVORIS }
                for ((categorie, votes) in categories) Puce("${categorie.libelle} ${votes.size}", categorie == choisie) { filtre = categorie.name }
            }
        }
        for ((categorie, tous) in categories) {
            if (choisie != null && categorie != choisie) continue
            val votes = if (seulsFavoris) tous.filter { it.uid in etat.favoris } else tous
            if (votes.isEmpty()) continue
            item(key = "categorie-${categorie.name}") {
                Row(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp).surSalle(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarqueCategorie(categorie)
                    Text(categorie.libelle, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                }
            }
            items(votes, key = { it.uid }) { s ->
                CarteVote(
                    s.fiche.titreSimple, s.date, etat.votes[s.uid], "À voter", precision = precision(s),
                    action = onFavori?.let { marquer -> { Etoile(s.uid in etat.favoris) { marquer(s.uid, it) } } },
                ) { onOuvrir(s.uid) }
            }
        }
    }
}

/** Un écran sans contenu dit pourquoi, et propose la suite. La première action est la principale. */
@Composable
fun Vide(texte: String, vararg actions: Pair<String, () -> Unit>) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(texte, Modifier.surSalle(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        actions.forEachIndexed { i, (nom, action) ->
            val modifier = Modifier.heightIn(min = 48.dp)
            if (i == 0) Button(action, modifier) { Text(nom) } else TextButton(action, modifier.panneau()) { Text(nom) }
        }
    }
}
