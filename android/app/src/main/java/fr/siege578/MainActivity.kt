package fr.siege578

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.Memoire
import fr.siege578.donnees.NouvelleVersion
import fr.siege578.ui.Application
import fr.siege578.ui.COULEURS_CLAIRES
import fr.siege578.ui.COULEURS_SOMBRES
import fr.siege578.ui.Lancements
import fr.siege578.ui.ThemeSiege578
import fr.siege578.ui.VotesViewModel
import fr.siege578.ui.modeClair
import kotlinx.coroutines.launch

/** Voile des vieux téléphones, dont les icônes des barres restent blanches. */
private val SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)

class MainActivity : ComponentActivity() {
    private val nouvelleVersion by lazy {
        val reglages = getSharedPreferences("version", MODE_PRIVATE)
        val memoire = object : Memoire {
            override var texte: String?
                get() = reglages.getString("publiee", null)
                set(valeur) = reglages.edit { putString("publiee", valeur) }
        }
        NouvelleVersion(packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), memoire)
    }

    private val reglages by lazy { getSharedPreferences("reglages", MODE_PRIVATE) }
    private val tutorielVu get() = reglages.getBoolean("tutoriel-vu", false)

    private val annonces by lazy { Annonces(applicationContext) }
    private var annoncesActives by mutableStateOf(false)
    private var salle by mutableStateOf(true)

    /** Nombre d'ouvertures depuis la notification : chacune ramène à « À voter ». */
    private var retoursAccueil by mutableIntStateOf(0)

    /** La page qui explique les notifications, juste avant la question d'Android. */
    private var notificationsAExpliquer by mutableStateOf(false)

    /** Vrai si la demande vient de la case des paramètres et qu'Android risque de ne plus poser la question. */
    private var reglagesSiRefus = false

    private val autorisation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { accordee ->
        // Après deux refus, Android ne pose plus la question : seuls ses réglages permettent de changer d'avis.
        if (!accordee && reglagesSiRefus && !shouldShowRequestPermissionRationale(Annonces.AUTORISATION)) ouvrirReglages()
        suivreAnnonces()
    }

    private val modele: VotesViewModel by viewModels {
        viewModelFactory {
            initializer {
                val dao = Base.ouvrir(applicationContext).votes()
                VotesViewModel(
                    dao, Actualisation(dao), disparusVisibles = reglages.getBoolean("disparus", false),
                    retenirDisparus = { reglages.edit { putBoolean("disparus", it) } },
                    retenirAttente = Annonces(applicationContext)::vues,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        modeClair = reglages.getBoolean("mode-clair", false)
        salle = reglages.getBoolean("salle", true)
        habillerFenetre()
        super.onCreate(savedInstanceState)
        setContent {
            val version by nouvelleVersion.nom.collectAsStateWithLifecycle()
            ThemeSiege578 {
                Application(
                    modele, version, annoncesActives, ::changerAnnonces, retoursAccueil, !tutorielVu, ::finirTutoriel, ::changerMode, salle, ::changerSalle,
                    notificationsAExpliquer, ::demanderAutorisation,
                )
            }
        }
        if (tutorielVu) expliquerNotifications()
    }

    private fun changerSalle(voulue: Boolean) {
        if (voulue) Lancements(this).oublier()
        reglages.edit { putBoolean("salle", voulue) }
        salle = voulue
    }

    private fun changerMode(clair: Boolean) {
        reglages.edit { putBoolean("mode-clair", clair) }
        modeClair = clair
        habillerFenetre()
    }

    /** Les icônes des barres du téléphone et le fond de la fenêtre suivent le mode. */
    private fun habillerFenetre() {
        val barre = if (modeClair) SystemBarStyle.light(Color.TRANSPARENT, SCRIM) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(barre, barre)
        val fond = if (modeClair) COULEURS_CLAIRES.background else COULEURS_SOMBRES.background
        window.setBackgroundDrawable(fond.toArgb().toDrawable())
    }

    private fun finirTutoriel() {
        reglages.edit { putBoolean("tutoriel-vu", true) }
        expliquerNotifications()
    }

    /** Une seule fois, et après le tutoriel. Avant Android 13, il n'y a rien à demander. */
    private fun expliquerNotifications() {
        notificationsAExpliquer = Build.VERSION.SDK_INT >= 33 && !annonces.demandees && !annonces.autorisees
    }

    private fun demanderAutorisation() {
        annonces.demandees = true
        notificationsAExpliquer = false
        if (Build.VERSION.SDK_INT >= 33) autorisation.launch(Annonces.AUTORISATION)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!intent.getBooleanExtra(DEPUIS_ANNONCE, false)) return
        retoursAccueil++
        modele.chercher()
    }

    private fun changerAnnonces(voulues: Boolean) {
        annonces.voulues = voulues
        if (voulues && !annonces.autorisees) {
            annonces.demandees = true
            reglagesSiRefus = !shouldShowRequestPermissionRationale(Annonces.AUTORISATION)
            if (Build.VERSION.SDK_INT >= 33) autorisation.launch(Annonces.AUTORISATION) else ouvrirReglages()
        }
        suivreAnnonces()
    }

    private fun suivreAnnonces() {
        annoncesActives = annonces.actives
        annonces.planifier()
    }

    private fun ouvrirReglages() =
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    override fun onRestart() {
        super.onRestart()
        modele.rafraichir()
    }

    override fun onStart() {
        super.onStart()
        suivreAnnonces() // l'autorisation a pu changer dans les réglages d'Android
        lifecycleScope.launch { nouvelleVersion.chercher() }
    }
}
