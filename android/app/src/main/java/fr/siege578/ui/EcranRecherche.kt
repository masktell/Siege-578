package fr.siege578.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.correspond

private const val INVITE = "Une loi, un parti ou un député"

@Composable
fun ChampRecherche(saisie: String, invite: String, onSaisie: (String) -> Unit) = OutlinedTextField(
    saisie, onSaisie, Modifier.fillMaxWidth().padding(16.dp).semantics { contentDescription = invite }, singleLine = true,
    // Dans le champ, et non sur son bord, où la salle est derrière.
    placeholder = { Text(invite) },
    trailingIcon = { if (saisie.isNotEmpty()) TextButton({ onSaisie("") }) { Text("Effacer") } },
    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
)

/** Une loi, un parti ou un député, parmi tous les scrutins de l'application. */
@Composable
fun EcranRecherche(etat: EtatApp, onGroupe: (String) -> Unit, onDepute: (String) -> Unit, onLoi: (String) -> Unit = {}) {
    if (!etat.charge) return
    if (etat.scrutins.isEmpty()) return Vide("Aucune loi dans l’application pour l’instant.")
    var saisie by rememberSaveable { mutableStateOf("") }
    val groupes = remember(etat.partis, saisie) {
        etat.partis.filter { correspond("${it.nom} ${it.sigle}", saisie) }
    }
    val deputes = remember(etat.annuaire, saisie) {
        if (saisie.isBlank()) emptyList() else etat.annuaire.filter { correspond(it.nom, saisie) }
    }
    val lois = remember(etat.lois, saisie) {
        if (saisie.isBlank()) emptyList()
        else etat.lois.flatMap { loi -> loi.scrutins.filter { correspond(it, loi.titre, dateCourte(it.date), saisie) } }
    }
    Column(Modifier.fillMaxSize()) {
        ChampRecherche(saisie, INVITE) { saisie = it }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(lois, key = { it.uid }) { s ->
                CarteVote(s.fiche.titreSimple, s.date, etat.votes[s.uid], "À voter", precision = "Loi") { onLoi(s.uid) }
            }
            items(groupes, key = { it.organeRef }) { LigneNom(it.nom, it.sigle, it) { onGroupe(it.organeRef) } }
            items(deputes, key = { it.id }) { d ->
                val groupe = etat.groupes[d.groupe]
                LigneNom(d.nom, groupe?.sigle, groupe) { onDepute(d.id) }
            }
            if (lois.isEmpty() && groupes.isEmpty() && deputes.isEmpty()) item {
                Text(
                    if (etat.annuaire.isEmpty()) "Aucun résultat. Le vote des députés n’est pas encore téléchargé : rouvrez l’application avec une connexion."
                    else "Aucun résultat.",
                    Modifier.padding(horizontal = 16.dp).surSalle(), color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}
