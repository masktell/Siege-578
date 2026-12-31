package fr.siege578.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.Depute
import fr.siege578.domaine.EGALITE
import fr.siege578.domaine.VotesAvec
import fr.siege578.domaine.votesAvec
import fr.siege578.domaine.votesAvecDepute
import fr.siege578.donnees.Choix
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.Scrutin

/** Les votes d'un groupe sur tous les scrutins, face à ceux de l'utilisateur, puis ses députés. */
@Composable
fun EcranGroupe(
    organeRef: String, etat: EtatApp, onOuvrir: (String) -> Unit, onRetour: () -> Unit, onDepute: (String) -> Unit = {},
) {
    val groupe = etat.groupes[organeRef]
    val avec = remember(organeRef, etat.scrutins, etat.votes) { votesAvec(organeRef, etat.votes, etat.scrutins) }
    val membres = remember(organeRef, etat.annuaire) { etat.annuaire.filter { it.groupe == organeRef } }
    val abstentions = etat.statistiques.abstentionsGroupes.find { it.id == organeRef }?.part
    PageBilan(
        organeRef, groupe?.nom ?: "Groupe inconnu", null, avec, onOuvrir, onRetour,
        note = abstentions?.let { "Abstentions et non-votes de ses députés : ${it.taux}\u00A0%" },
        membres = membres, onDepute = onDepute,
        hemicycle = if (membres.any { it.siege != null }) { salle -> HemicycleParti(salle, membres, groupe, onDepute) } else null,
    )
}

/** Les votes d'un député face à ceux de l'utilisateur. */
@Composable
fun EcranDepute(
    id: String, etat: EtatApp, onOuvrir: (String) -> Unit, onRetour: () -> Unit,
    chargerPhoto: (String) -> ByteArray? = ::telechargerPhoto,
) {
    val depute = etat.annuaire.find { it.id == id }
    val groupe = etat.groupes[depute?.groupe]
    val avec = remember(id, etat.scrutins, etat.votes, etat.deputes) {
        votesAvecDepute(id, etat.votes, etat.scrutins, etat.deputes)
    }
    val nom = depute?.nom ?: "Député inconnu"
    PageBilan(
        id, nom, { PhotoDepute(id, nom, groupe, chargerPhoto) }, avec, onOuvrir, onRetour, note = groupe?.nom,
        hemicycle = depute?.siege?.let { siege -> { salle -> HemicycleDepute(salle, siege, groupe) } },
    )
}

/** Titre, taux d'accord et compteurs, puis les listes en menus déroulants fermés. */
@Composable
private fun PageBilan(
    id: String, nom: String, image: (@Composable () -> Unit)?, avec: VotesAvec,
    onOuvrir: (String) -> Unit, onRetour: () -> Unit, note: String?,
    membres: List<Depute> = emptyList(), onDepute: (String) -> Unit = {}, hemicycle: (@Composable (Salle) -> Unit)? = null,
) {
    // Hors de la liste, qui oublie ce qui sort de l'écran.
    val salle = if (hemicycle != null) rememberSalle() else null
    var ouverts by rememberSaveable { mutableStateOf(listOf<String>()) }
    val basculer = { titre: String -> ouverts = if (titre in ouverts) ouverts - titre else ouverts + titre }
    Column(Modifier.fillMaxSize()) {
        Retour(onRetour)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        image?.invoke()
                        Column(Modifier.weight(1f)) {
                            Text(
                                nom, Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                            )
                            if (note != null) Text(
                                note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val accord = avec.accord(id)
                    val parCategorie = avec.parCategorie()
                    if (accord != null || parCategorie.isNotEmpty()) Partie("Accord avec vous")
                    accord?.let {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "${accord.taux} %", Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineMedium,
                                fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "d’accord avec vous, sur " + if (accord.communs > 1) "vos ${accord.communs} votes pour ou contre" else "votre seul vote pour ou contre", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (parCategorie.isNotEmpty()) AccordsParCategorie(parCategorie)
                    Partie("Ses votes en général")
                    Text(
                        "Vos votes personnels ne comptent pas ici.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Compteurs(listOf(
                        Triple(avec.nombre(Choix.ABSTENTION), ABSTENTION_OU_NON_VOTE, Choix.ABSTENTION), Triple(avec.total, "Votes au total", null),
                    ))
                    if (salle != null) hemicycle?.invoke(salle)
                }
            }
            val votes = { titre: String, scrutins: List<Scrutin> ->
                volet(titre, scrutins, titre in ouverts, { basculer(titre) }, { "$titre-${it.uid}" }) { s ->
                    val position = avec.positions[s.uid]
                    CarteVote(
                        s.fiche.titreSimple, s.date, Choix.deCode(position), if (position == EGALITE) "Égalité" else NON_COMPTE, ABSTENTION_OU_NON_VOTE,
                    ) { onOuvrir(s.uid) }
                }
            }
            votes("Même choix que vous", avec.communs)
            votes("Choix différent", avec.opposes)
            votes(NON_COMPTE, avec.sansPosition)
            votes("Vous vous êtes abstenu (non compté)", avec.abstentions)
            // Sans la position : elle influencerait le vote de l'utilisateur.
            volet(A_VOTER, avec.aVoter, A_VOTER in ouverts, { basculer(A_VOTER) }, { "$A_VOTER-${it.uid}" }) { s ->
                CarteVote(s.fiche.titreSimple, s.date, null, "À voter") { onOuvrir(s.uid) }
            }
            volet("Ses députés", membres, "Ses députés" in ouverts, { basculer("Ses députés") }, { it.id }) { d ->
                LigneNom(d.nom, null, null) { onDepute(d.id) }
            }
        }
    }
}

@Composable
private fun Partie(titre: String) = Text(
    titre, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
)

private const val A_VOTER = "Pas encore votés par vous"
private const val NON_COMPTE = "Non compté"

private fun <T> LazyListScope.volet(
    titre: String, lignes: List<T>, ouvert: Boolean, onBasculer: () -> Unit, cle: (T) -> Any, ligne: @Composable (T) -> Unit,
) {
    if (lignes.isEmpty()) return
    item(key = titre) {
        EnteteVolet(titre, lignes.size, ouvert, Modifier.padding(horizontal = 16.dp, vertical = 5.dp), onBasculer)
    }
    if (ouvert) items(lignes, key = cle) { ligne(it) }
}

@Composable
fun LigneNom(nom: String, sigle: String?, groupe: GroupeEntite?, onClic: () -> Unit) = Row(
    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().panneau().heightIn(min = 48.dp).clickable(onClick = onClic)
        .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (groupe != null) Pastille(groupe)
    Text(nom, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    if (sigle != null) Text(sigle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
