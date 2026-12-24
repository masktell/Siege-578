package fr.siege578

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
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

    private val modele: VotesViewModel by viewModels {
        viewModelFactory {
            initializer {
                val dao = Base.ouvrir(applicationContext).votes()
                val reglages = getSharedPreferences("reglages", MODE_PRIVATE)
                VotesViewModel(
                    dao, Actualisation(dao), disparusVisibles = reglages.getBoolean("disparus", false),
                    retenirDisparus = { reglages.edit { putBoolean("disparus", it) } },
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
            ThemeSiege578 { Application(modele, version) }
        }
    }

    override fun onRestart() {
        super.onRestart()
        modele.rafraichir()
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { nouvelleVersion.chercher() }
    }
}
