package fr.siege578.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.siege578.donnees.LIEN_LECTURE
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAILLE_IMPORT = 2 * 1024 * 1024

@Composable
private fun Page(titre: String, onRetour: () -> Unit, contenu: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
    Retour(onRetour)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            titre, Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
        )
        contenu()
    }
}

@Composable
fun EcranParametres(
    etat: EtatApp, onDisparus: (Boolean) -> Unit, annonces: Boolean = false, onAnnonces: (Boolean) -> Unit = {},
    onTutoriel: () -> Unit = {}, onModeClair: (Boolean) -> Unit = {},
    salle: Boolean = false, onSalle: (Boolean) -> Unit = {}, onRetour: () -> Unit,
) =
    Page("Paramètres", onRetour) {
        Apparence(onModeClair)
        Case("Salle en fond", salle, onSalle)
        OutlinedTextField(
            LIEN_LECTURE, {}, Modifier.fillMaxWidth(), readOnly = true,
            label = { Text("Dossier pCloud des fiches") },
            supportingText = { Text("L’application y lit les fiches. Vos votes n’y sont jamais envoyés.") },
        )
        Column {
            Case("M’avertir des nouveaux votes", annonces, onAnnonces)
            Text(
                "Une notification, 2 à 3 fois par semaine, et rien d’autre." + if (annonces) "" else " Cochez la case\u00A0: au besoin, Android vous demandera l’autorisation.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (etat.disparus.isNotEmpty()) Case("Afficher les partis disparus", etat.disparusVisibles, onDisparus)
        OutlinedButton(onTutoriel, Modifier.fillMaxWidth()) { Text("Revoir le tutoriel") }
        val contexte = LocalContext.current
        val version = remember { contexte.packageManager.getPackageInfo(contexte.packageName, 0).versionName }
        Text(
            "Version $version", style = MaterialTheme.typography.bodySmall, fontFamily = CHIFFRES,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

/** Le changement se voit aussitôt : pas de bouton pour valider. */
@Composable
private fun Apparence(onModeClair: (Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Apparence", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("Sombre" to false, "Clair" to true).forEachIndexed { rang, (nom, clair) ->
            SegmentedButton(
                selected = modeClair == clair, onClick = { onModeClair(clair) }, shape = SegmentedButtonDefaults.itemShape(rang, 2),
                modifier = Modifier.heightIn(min = 48.dp),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer, activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            ) { Text(nom) }
        }
    }
}

@Composable
private fun Case(texte: String, cochee: Boolean, onChanger: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(cochee, role = Role.Checkbox, onValueChange = onChanger),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(cochee, null)
    Text(texte, style = MaterialTheme.typography.bodyLarge)
}

private val AIDE = listOf(
    "Comment ça marche\u00A0?" to "Choisissez une loi, lisez-la, puis votez pour, contre ou abstention. Ensuite seulement, l’application montre ce que les députés ont voté.",
    "Comment revoir le tutoriel\u00A0?" to "Ouvrez le menu, puis «\u00A0Paramètres\u00A0», et touchez «\u00A0Revoir le tutoriel\u00A0».",
    "Comment passer en mode clair ou sombre\u00A0?" to "Ouvrez le menu, puis «\u00A0Paramètres\u00A0», et choisissez l’apparence. L’application s’en souvient.",
    "Comment couper la salle en fond\u00A0?" to "Ouvrez le menu, puis «\u00A0Paramètres\u00A0», et décochez «\u00A0Salle en fond\u00A0». Elle suit les mouvements du téléphone et use un peu plus de batterie.",
    "Pourquoi le résultat est-il caché\u00A0?" to "Pour ne pas vous influencer. Avant votre vote, la page ne dit ni qui a demandé quoi, ni quel parti défend quelle idée, ni si la loi a été adoptée.",
    "Quelles lois trouve-t-on ici\u00A0?" to "Celles dont le sort est décidé pour de bon, acceptées ou refusées. Une loi encore en discussion attend la fin des débats.",
    "Comment avoir les nouvelles lois\u00A0?" to "Elles s’annoncent en haut de «\u00A0À voter\u00A0»\u00A0: touchez «\u00A0Ajouter\u00A0». Pour des lois plus anciennes, ouvrez le menu, puis «\u00A0Ajouter des lois\u00A0».",
    "Quand suis-je averti des nouvelles lois\u00A0?" to "L’application regarde à 5\u00A0h\u00A030, 10\u00A0h, 12\u00A0h, 16\u00A0h et 20\u00A0h, et envoie une seule notification par jour. Quand le téléphone est en veille, elle peut arriver plus tard. Une case dans les paramètres permet de l’arrêter, ou de l’activer si vous l’aviez refusée.",
    "Comment retrouver un ancien vote\u00A0?" to "Ouvrez «\u00A0Mes votes\u00A0» et tapez un mot du titre, ou la date du vote, dans la barre de recherche.",
    "Je me suis trompé de vote" to "Touchez «\u00A0Modifier\u00A0» sur la page de la loi, pour changer votre vote ou l’annuler. Plus tard, vous la retrouvez dans «\u00A0Mes votes\u00A0».",
    "Comment garder une loi en favori\u00A0?" to "Après votre vote, touchez l’étoile, sur la page de la loi ou dans «\u00A0Mes votes\u00A0». Le bouton «\u00A0Favoris\u00A0» de cette liste ne montre plus que ces lois. Annuler un vote retire la loi des favoris.",
    "Comment sont calculés mes accords avec les partis\u00A0?" to "Avec vos votes pour et contre seulement. Quand vous vous abstenez, vous ne prenez pas position\u00A0: cette loi ne compte pas.",
    "Et si un parti change de nom\u00A0?" to "Ses votes d’avant et d’après sont réunis sous son nom actuel. Un parti qui n’existe plus sort du bilan et de la recherche\u00A0; une case pour le revoir apparaît alors dans les paramètres.",
    "Que montre la page Direct\u00A0?" to "Ce que l’Assemblée filme en ce moment, dans l’hémicycle et en commission. Hors des séances, elle annonce la prochaine. Un direct a besoin d’une connexion\u00A0: comptez environ 340\u00A0Mo par heure.",
    "Qui écrit ces pages\u00A0?" to "Une intelligence artificielle, à partir des documents de l’Assemblée nationale. Une erreur reste possible\u00A0: le texte de loi est là pour vérifier, et tous les débats après votre vote.",
    "Qui voit mes votes\u00A0?" to "Personne\u00A0: ils restent sur ce téléphone. «\u00A0Sauvegarde\u00A0», dans le menu, en fait une copie.",
)

@Composable
fun EcranAide(onRetour: () -> Unit) = Page("Aide", onRetour) {
    for ((question, reponse) in AIDE) Volet(question) {
        Text(reponse, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

private const val LIEN_GITHUB = "https://github.com/masktell"
private val SOUTIEN = listOf(
    "Siège 578 est gratuit et sans publicité. Mais il faut bien l’avouer : les députés votent beaucoup, parlent encore plus, et il leur arrive de parler longtemps pour ne pas dire grand-chose. Il faut bien que quelqu’un lise tout ça et fasse le tri !",
    "Ce quelqu’un, c’est une intelligence artificielle. Elle ne s’endort jamais pendant les débats, mais elle se fait payer : quelques centimes par fiche, de ma poche.",
    "Avec 1 € par mois, moins qu’un café au comptoir, vous lui offrez de quoi écrire une quinzaine de fiches pour tout le monde. Et vous vous épargnez des heures de discours : franchement, c’est une affaire. Merci ! ☕",
)
private const val LIEN_CAFE = "https://buymeacoffee.com/masktell"

@Composable
fun EcranCredits(onRetour: () -> Unit) = Page("Crédits", onRetour) {
    val navigateur = LocalUriHandler.current
    val ouvrir = { lien: String -> runCatching { navigateur.openUri(lien) }; Unit } // sans navigateur, rien ne s'ouvre
    Text("Fait par masktell", style = MaterialTheme.typography.titleMedium)
    OutlinedButton({ ouvrir(LIEN_GITHUB) }, Modifier.fillMaxWidth()) { Text("github.com/masktell") }
    for (paragraphe in SOUTIEN) {
        Text(paragraphe, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button({ ouvrir(LIEN_CAFE) }, Modifier.fillMaxWidth()) { Text("M’offrir un café avec Buy Me a Coffee") }
    Text(
        "Votes, textes, comptes rendus et vidéos : Assemblée nationale.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        "Décor de l’hémicycle et salle en fond : photos de Louis Barret (CC0), Dev Jadiya (CC BY-SA 4.0), Clément Baillon (CC BY-SA 4.0), NonOmnisMoriar (CC BY-SA 3.0) et Chatsam (CC BY-SA 3.0), " +
            "Wikimedia Commons, découpées et redressées. L’image de la salle est sous licence CC BY-SA 4.0.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        "Les personnes de la salle sont inventées : corps, vêtements et coiffures de MakeHuman, MargaretToigo, Mindfront et kwnet_at (CC0).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun EcranMesVotes(modele: VotesViewModel, nombre: Int, onRetour: () -> Unit) = Page("Sauvegarde", onRetour) {
    val resolveur = LocalContext.current.contentResolver
    val portee = rememberCoroutineScope()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) portee.launch {
            val reussi = try {
                val texte = modele.exporterVotes()
                withContext(Dispatchers.IO) {
                    resolveur.openOutputStream(uri, "wt")!!.use { it.write(texte.toByteArray()) }
                }
                true
            } catch (_: Exception) {
                false
            }
            modele.annoncer(if (reussi) "Vos votes sont enregistrés dans le fichier." else "Le fichier n’a pas pu être écrit.", !reussi)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) portee.launch {
            val texte = try {
                withContext(Dispatchers.IO) {
                    resolveur.openInputStream(uri)!!.use { flux ->
                        flux.readNBytesCompat(TAILLE_IMPORT).decodeToString()
                    }
                }
            } catch (_: Exception) {
                return@launch modele.annoncer("Le fichier n’a pas pu être lu.", true)
            }
            modele.importerVotes(texte)
        }
    }
    Text(
        "Vos votes ($nombre) ne sont que sur ce téléphone. Enregistrez-les dans un fichier pour en garder une copie ou changer de téléphone.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Button(onClick = { exporter.launch("mes-votes-${LocalDate.now()}.json") }, enabled = nombre > 0) { Text("Exporter mes votes") }
    OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
        Text("Importer des votes")
    }
    Text(
        "À l’import, un vote du fichier remplace celui du même texte. Vos autres votes restent.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** `InputStream.readNBytes` demande Android 13. */
private fun java.io.InputStream.readNBytesCompat(maximum: Int): ByteArray {
    val sortie = java.io.ByteArrayOutputStream()
    val tampon = ByteArray(16 * 1024)
    while (sortie.size() < maximum) {
        val lus = read(tampon, 0, minOf(tampon.size, maximum - sortie.size()))
        if (lus < 0) break
        sortie.write(tampon, 0, lus)
    }
    return sortie.toByteArray()
}
