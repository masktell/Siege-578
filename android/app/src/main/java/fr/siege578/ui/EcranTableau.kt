package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.Accord
import fr.siege578.domaine.AccordsCategorie
import fr.siege578.domaine.Part
import fr.siege578.domaine.Rang
import fr.siege578.domaine.Statistiques
import fr.siege578.domaine.accordsParCategorie
import fr.siege578.domaine.votesTranches
import fr.siege578.donnees.GroupeEntite

/** Sous ce nombre de votes, un taux d'accord ne dit presque rien. */
private const val VOTES_FIABLES = 20

/** Longueur d'un classement de députés : au-delà, les écarts ne disent plus rien. */
private const val PREMIERS = 20

private val VUES = listOf("Moi", "Partis", "Députés")

@Composable
fun EcranTableau(
    etat: EtatApp, onGroupe: (String) -> Unit, onDepute: (String) -> Unit = {}, onDomaines: () -> Unit = {}, onVoter: () -> Unit = {},
) {
    if (!etat.charge) return
    var vue by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Onglets(VUES, vue) { vue = it }
        when (vue) {
            0 -> Moi(etat, onGroupe, onDomaines, onVoter)
            1 -> Classements(etat, CLASSEMENTS_PARTIS, onGroupe)
            else -> Classements(etat, CLASSEMENTS_DEPUTES, onDepute)
        }
    }
}

private class Classement(
    val titre: String, val explication: String, val deputes: Boolean,
    /** Le calcul d'une ligne, en toutes lettres. */
    val detail: (Part) -> String,
    val rangs: (Statistiques) -> List<Rang>,
)

private val CLASSEMENTS_PARTIS = listOf(
    Classement(
        "Abstentions et non-votes",
        "Plus le chiffre est haut, plus les députés du parti se sont abstenus ou n’ont pas voté.",
        false, { "${compte(it.nombre, "abstention ou non-vote", "abstentions et non-votes")} sur ${compte(it.total, "vote possible", "votes possibles")}" },
    ) { it.abstentionsGroupes },
    Classement(
        "Votent-ils tous pareil ?", "À 100 %, tous les votants du parti font le même choix. Plus le chiffre baisse, plus ils sont divisés.",
        false, { "${compte(it.nombre, "vote suit", "votes suivent")} la majorité du parti, sur ${it.total}" },
    ) { it.cohesionGroupes },
)

private val CLASSEMENTS_DEPUTES = listOf(
    Classement(
        "Abstentions et non-votes",
        "Les députés qui se sont le plus souvent abstenus ou n’ont pas voté. On ne sait pas s’ils étaient absents.",
        true, { "${compte(it.nombre, "abstention ou non-vote", "abstentions et non-votes")} sur ${compte(it.total, "vote", "votes")}" },
    ) { it.abstentionsDeputes },
    Classement(
        "Votes différents de leur parti", "Les députés qui votent le plus souvent autrement que la majorité de leur parti.",
        true, { "${compte(it.nombre, "choix différent", "choix différents")} sur ${compte(it.total, "vote", "votes")}" },
    ) { it.differentsDeputes },
)

/** « les 13 lois de l’application ». */
fun loisDeLApplication(n: Int) = if (n > 1) "les $n lois de l’application" else "la seule loi de l’application"

private fun compte(nombre: Int, un: String, plusieurs: String) = "$nombre ${if (nombre > 1) plusieurs else un}"

/** Des classements repliés, sur tous les scrutins de l'application. */
@Composable
private fun Classements(etat: EtatApp, classements: List<Classement>, onOuvrir: (String) -> Unit) {
    val s = etat.statistiques
    if (s.scrutins == 0) return Vide("Le vote des députés n’est pas encore téléchargé. Rouvrez l’application avec une connexion.")
    var ouverts by rememberSaveable(classements.first().deputes) { mutableStateOf(listOf<String>()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Statistiques générales", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                Text(
                    "Calculées sur ${loisDeLApplication(s.scrutins)}. Vos votes personnels ne comptent pas ici." +
                        if (s.scrutins < VOTES_FIABLES) " Avec si peu de lois, ces classements varient encore beaucoup." else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        for (c in classements) {
            val rangs = c.rangs(s).filter { c.deputes || it.id !in etat.caches }
            val ouvert = c.titre in ouverts
            item(key = c.titre) {
                EnteteVolet(c.titre, null, ouvert, Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    ouverts = if (ouvert) ouverts - c.titre else ouverts + c.titre
                }
            }
            if (!ouvert) continue
            item(key = "${c.titre}-explication") {
                val suite = when {
                    rangs.isEmpty() -> " Aucun pour l’instant."
                    c.deputes && rangs.size > PREMIERS -> " Voici les $PREMIERS premiers sur ${rangs.size}."
                    else -> ""
                }
                Text(
                    c.explication + suite, Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(if (c.deputes) rangs.take(PREMIERS) else rangs, key = { "${c.titre}-${it.id}" }) { rang ->
                LigneRang(rang, etat.groupes[rang.groupe], c.deputes, c.detail(rang.part)) { onOuvrir(rang.id) }
            }
            // Présidence de séance, ou mandat commencé ou fini entre deux votes.
            if (c.deputes && rangs.take(PREMIERS).any { it.part.total < s.scrutins }) item(key = "${c.titre}-total") {
                Text(
                    "Quand un total est plus petit, le député présidait la séance ou n’était pas en fonction ce jour-là.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LigneRang(rang: Rang, groupe: GroupeEntite?, depute: Boolean, detail: String, onClic: () -> Unit) = Column(
    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().panneau()
        .clickable(onClick = onClic).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(7.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (depute) Pastille(groupe)
        Text(rang.nom ?: groupe?.nom ?: "Groupe inconnu", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (depute && groupe != null) Text(
            groupe.sigle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (depute) "${rang.part.nombre}" else "${rang.part.taux} %",
            style = MaterialTheme.typography.titleMedium, fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.primary,
        )
    }
    if (!depute) Jauge(rang.part.nombre.toFloat() / rang.part.total, groupe)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Les partis les plus proches d'abord ; les autres, le calcul et les domaines à la demande. */
@Composable
private fun Moi(etat: EtatApp, onGroupe: (String) -> Unit, onDomaines: () -> Unit, onVoter: () -> Unit) {
    if (etat.votes.isEmpty()) return Vide("Votez une première fois pour voir de quels partis vous êtes proche.", "Voir les lois à voter" to onVoter)
    val votes = votesTranches(etat.votes).size
    if (votes == 0) return Vide(
        "Vous vous êtes abstenu à chaque fois. Votez pour ou contre une loi pour voir de quels partis vous êtes proche.",
        "Voir les lois à voter" to onVoter,
    )
    var tous by rememberSaveable { mutableStateOf(false) }
    val accords = etat.accords.filter { it.organeRef !in etat.caches }
    // À égalité avec le dernier montré, un parti l'est aussi.
    val limite = accords.getOrNull(PLUS_PROCHES - 1)?.taux ?: 0
    val proches = accords.takeWhile { it.taux >= limite }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        item(key = "titre") {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Les partis les plus proches de vous", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                Text(
                    "D’après " + (if (votes > 1) "vos $votes votes pour ou contre." else "votre seul vote pour ou contre.") +
                        if (votes < VOTES_FIABLES) " Il en faut une vingtaine pour un résultat fiable." else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(if (tous) accords else proches, key = { it.organeRef }) { LigneAccord(it, etat.groupes[it.organeRef]) { onGroupe(it.organeRef) } }
        if (proches.size < accords.size) item(key = "tous") {
            TextButton({ tous = !tous }, Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp)) {
                Text(if (tous) "Voir moins" else "Voir les ${accords.size} partis")
            }
        }
        item(key = "suite") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EnteteLien("Domaine par domaine", onDomaines)
                Volet("Comment c’est calculé ?") {
                    Text(
                        "Seuls vos votes pour et contre comptent : quand vous vous abstenez, vous ne prenez pas position. On regarde combien de fois la majorité du parti a fait le même choix que vous. Si le parti s’est abstenu, n’a pas voté, ou s’est partagé à égalité, c’est un choix différent. Touchez un parti pour voir le détail.",
                        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** La part de chaque domaine dans les votes de l'utilisateur, puis les partis les plus proches dans chacun. */
@Composable
fun EcranDomaines(etat: EtatApp, onGroupe: (String) -> Unit, onRetour: () -> Unit) = Column(Modifier.fillMaxSize()) {
    Retour(onRetour, "Domaine par domaine")
    MoiParCategorie(etat, onGroupe)
}

/** Partis montrés dans une catégorie avant de la déplier. */
private const val PLUS_PROCHES = 3

@Composable
private fun MoiParCategorie(etat: EtatApp, onGroupe: (String) -> Unit) {
    val categories = remember(etat.votes, etat.scrutins, etat.caches) {
        accordsParCategorie(etat.votes, etat.scrutins).map { c -> c.copy(accords = c.accords.filter { it.organeRef !in etat.caches }) }
    }
    var ouvertes by rememberSaveable { mutableStateOf(listOf<String>()) }
    val parts = remember(etat.votes, etat.scrutins) { parCategorie(etat.scrutins.filter { it.uid in etat.votes }).mapValues { it.value.size } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (parts.isNotEmpty()) item { Camembert(parts, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) }
        item {
            Text(
                if (categories.isEmpty()) "Aucun vote pour ou contre à comparer avec les partis pour l’instant."
                else "Les partis les plus proches de vous dans chaque domaine." +
                    if (categories.any { it.votes < VOTES_FIABLES }) " Avec peu de votes, l’ordre change encore vite." else "",
                Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(categories, key = { it.categorie.name }) { c ->
            val nom = c.categorie.name
            GraphiqueCategorie(c, etat.groupes, nom in ouvertes, onGroupe) {
                ouvertes = if (nom in ouvertes) ouvertes - nom else ouvertes + nom
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Volet("Comment c’est calculé ?") {
                    Text(
                        "Le graphique montre tous vos votes. Les partis, eux, sont comparés à vos seuls votes pour et contre : quand vous vous abstenez, vous ne prenez pas position. À droite de chaque ligne : les votes identiques, sur les votes comparés. Si le parti s’est abstenu, n’a pas voté, ou s’est partagé à égalité, c’est un choix différent.",
                        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun GraphiqueCategorie(
    c: AccordsCategorie, groupes: Map<String, GroupeEntite>, ouverte: Boolean, onGroupe: (String) -> Unit, onBasculer: () -> Unit,
) = Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().panneau().padding(vertical = 12.dp)) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MarqueCategorie(c.categorie)
        Text(c.categorie.libelle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(
            compte(c.votes, "vote comparé", "votes comparés"), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (c.accords.isEmpty()) Text(
        "Aucun parti n’a de position sur ces votes.", Modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (accord in if (ouverte) c.accords else c.accords.take(PLUS_PROCHES)) {
        LigneGraphique(accord, groupes[accord.organeRef]) { onGroupe(accord.organeRef) }
    }
    if (c.accords.size > PLUS_PROCHES) Text(
        if (ouverte) "Voir moins" else "Voir les ${c.accords.size} partis",
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onBasculer).padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun LigneGraphique(accord: Accord, groupe: GroupeEntite?, onClic: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClic).clearAndSetSemantics {
        contentDescription = "${groupe?.nom ?: "Groupe inconnu"} : ${accord.taux} %, " +
            compte(accord.accords, "vote identique", "votes identiques") + " sur ${accord.communs}"
        onClick { onClic(); true }
    }.padding(horizontal = 16.dp, vertical = 11.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(groupe?.sigle ?: "?", Modifier.width(66.dp), maxLines = 1, style = MaterialTheme.typography.labelLarge)
    Box(Modifier.weight(1f)) { Jauge(accord.accords.toFloat() / accord.communs, groupe) }
    Text(
        "${accord.taux} %", Modifier.width(50.dp), textAlign = TextAlign.End, maxLines = 1,
        style = MaterialTheme.typography.labelLarge, fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.primary,
    )
    Text(
        "${accord.accords}/${accord.communs}", Modifier.width(44.dp), textAlign = TextAlign.End, maxLines = 1,
        style = MaterialTheme.typography.labelMedium, fontFamily = CHIFFRES, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LigneAccord(accord: Accord, groupe: GroupeEntite?, onClic: () -> Unit) = Column(
    Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().panneau().clickable(onClick = onClic)
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(groupe?.nom ?: "Groupe inconnu", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(
            "${accord.taux} %", style = MaterialTheme.typography.titleLarge, fontFamily = CHIFFRES,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Jauge(accord.accords.toFloat() / accord.communs, groupe)
    Text(
        (if (accord.accords > 1) "${accord.accords} votes identiques" else "${accord.accords} vote identique") + " sur ${accord.communs}",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Barre à la couleur du groupe. */
@Composable
private fun Jauge(part: Float, groupe: GroupeEntite?) {
    val forme = RoundedCornerShape(3.dp)
    Box(
        Modifier.fillMaxWidth().height(6.dp).clip(forme).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, forme).clearAndSetSemantics {},
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(couleurGroupe(groupe?.couleur)))
    }
}
