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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.correspond

/** Un parti ou un député, parmi tous les scrutins de l'application. */
@Composable
fun EcranRecherche(etat: EtatApp, onGroupe: (String) -> Unit, onDepute: (String) -> Unit) {
    if (!etat.charge) return
    if (etat.scrutins.isEmpty()) return Vide("Aucun vote dans l’application pour l’instant.")
    var saisie by rememberSaveable { mutableStateOf("") }
    val groupes = remember(etat.partis, saisie) {
        etat.partis.filter { correspond("${it.nom} ${it.sigle}", saisie) }
    }
    val deputes = remember(etat.annuaire, saisie) {
        if (saisie.isBlank()) emptyList() else etat.annuaire.filter { correspond(it.nom, saisie) }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            saisie, { saisie = it }, Modifier.fillMaxWidth().padding(16.dp), singleLine = true,
            label = { Text("Parti ou député") },
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(groupes, key = { it.organeRef }) { LigneNom(it.nom, it.sigle, it) { onGroupe(it.organeRef) } }
            items(deputes, key = { it.id }) { d ->
                val groupe = etat.groupes[d.groupe]
                LigneNom(d.nom, groupe?.sigle, groupe) { onDepute(d.id) }
            }
            if (groupes.isEmpty() && deputes.isEmpty()) item {
                Text(
                    if (etat.annuaire.isEmpty()) "Aucun résultat. Le vote des députés n’est pas encore téléchargé : touchez la flèche ronde, en haut."
                    else "Aucun résultat.",
                    Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
