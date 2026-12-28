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
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.Memoire
import fr.siege578.donnees.NouvelleVersion
import fr.siege578.ui.Application
import fr.siege578.ui.ThemeSiege578
import fr.siege578.ui.VotesViewModel
import kotlinx.coroutines.launch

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

    /** Nombre d'ouvertures depuis la notification : chacune ramène à « À voter ». */
    private var retoursAccueil by mutableIntStateOf(0)

    /** Vrai si la demande vient de la case des paramètres. */
    private var demandeParCase = false

    private val autorisation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { accordee ->
        // Après deux refus, Android ne pose plus la question : seuls ses réglages permettent de changer d'avis.
        if (!accordee && demandeParCase && !shouldShowRequestPermissionRationale(Annonces.AUTORISATION)) ouvrirReglages()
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
        val barre = SystemBarStyle.dark(Color.TRANSPARENT) // le thème est toujours sombre
        enableEdgeToEdge(barre, barre)
        super.onCreate(savedInstanceState)
        setContent {
            val version by nouvelleVersion.nom.collectAsStateWithLifecycle()
            ThemeSiege578 { Application(modele, version, annoncesActives, ::changerAnnonces, retoursAccueil, !tutorielVu, ::finirTutoriel) }
        }
        if (tutorielVu) demanderAutorisation()
    }

    private fun finirTutoriel() {
        reglages.edit { putBoolean("tutoriel-vu", true) }
        demanderAutorisation()
    }

    /** Une seule fois, et après le tutoriel : la question d'Android ne doit pas le recouvrir. */
    private fun demanderAutorisation() {
        if (Build.VERSION.SDK_INT < 33 || annonces.demandees) return
        annonces.demandees = true
        if (!annonces.autorisees) autorisation.launch(Annonces.AUTORISATION)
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
            demandeParCase = true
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
