package fr.siege578

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.ReglagesTelephone
import fr.siege578.ui.Application
import fr.siege578.ui.ThemeSiege578
import fr.siege578.ui.VotesViewModel

class MainActivity : ComponentActivity() {
    private val modele: VotesViewModel by viewModels {
        viewModelFactory {
            initializer {
                val dao = Base.ouvrir(applicationContext).votes()
                VotesViewModel(dao, ReglagesTelephone(applicationContext), Actualisation(dao))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val barre = SystemBarStyle.dark(Color.TRANSPARENT) // le thème est toujours sombre
        enableEdgeToEdge(barre, barre)
        super.onCreate(savedInstanceState)
        setContent { ThemeSiege578 { Application(modele) } }
    }
}
