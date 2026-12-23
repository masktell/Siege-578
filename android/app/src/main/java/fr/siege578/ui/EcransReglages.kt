package fr.siege578.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
fun EcranParametres(lien: String, enCours: Boolean, onEnregistrer: (String) -> Unit, onRetour: () -> Unit) =
    Page("Paramètres", onRetour) {
        var texte by rememberSaveable { mutableStateOf(lien) }
        Text(
            "Collez le lien d’accès au dossier pCloud qui contient les fiches. Il reste sur ce téléphone.",
            style = MaterialTheme.typography.bodyLarge,
        )
        OutlinedTextField(
            texte, { texte = it }, Modifier.fillMaxWidth(),
            label = { Text("Lien d’accès pCloud") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            maxLines = 4,
        )
        Button(onClick = { onEnregistrer(texte) }, enabled = !enCours && texte.isNotBlank()) {
            Text(if (enCours) "Vérification…" else "Tester et enregistrer")
        }
        Text(
            "Changer de lien n’efface jamais vos votes.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val contexte = LocalContext.current
        val version = remember { contexte.packageManager.getPackageInfo(contexte.packageName, 0).versionName }
        Text(
            "Version $version", style = MaterialTheme.typography.bodySmall, fontFamily = CHIFFRES,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Décor de l’hémicycle : photos de NonOmnisMoriar (CC BY-SA 3.0) et de Dev Jadiya (CC BY-SA 4.0), Wikimedia Commons, découpées et redressées.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun EcranMesVotes(modele: VotesViewModel, nombre: Int, onRetour: () -> Unit) = Page("Mes votes", onRetour) {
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
