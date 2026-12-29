package fr.siege578.ui

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.Dossier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class SalleDesOngletsTest {
    @get:Rule
    val page = createAndroidComposeRule<ComponentActivity>()

    private lateinit var base: Base
    private lateinit var modele: VotesViewModel
    private val vide = object : Dossier {
        override fun lister() = emptyMap<String, Long>()
        override fun telecharger(fileid: Long) = ByteArray(0)
    }

    @Before
    fun ouvrir() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        preparerTelephone()
        base = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Base::class.java).allowMainThreadQueries().build()
        modele = VotesViewModel(base.votes(), Actualisation(base.votes()), { vide })
    }

    @After
    fun fermer() {
        runBlocking { modele.viewModelScope.coroutineContext.job.cancelAndJoin() }
        base.close()
        Dispatchers.resetMain()
    }

    private fun seVoit() = trouverSalle(page.activity)!!.visibility == View.VISIBLE && capteurEcoute()

    @Test
    fun `la salle reste la meme sur les 5 onglets, et s'efface ailleurs`() {
        page.setContent { Application(modele, salle = true) }
        page.waitForIdle()
        val salle = trouverSalle(page.activity)
        for (onglet in listOf("Mes votes", "Bilan", "Direct", "Rechercher", "À voter")) {
            page.onNode((hasText(onglet) or hasContentDescription(onglet)) and isSelectable()).performClick()
            page.waitForIdle()
            assertSame(onglet, salle, trouverSalle(page.activity))
            assertTrue(onglet, seVoit())
        }
        page.onNodeWithContentDescription("Menu").performClick()
        page.onNodeWithText("Aide").performClick()
        page.waitForIdle()
        assertFalse(seVoit())
        page.onNodeWithText("‹ Retour").performClick()
        page.waitForIdle()
        assertTrue(seVoit())
    }

    @Test
    fun `la salle attend la fin du tutoriel`() {
        page.setContent { Application(modele, tutorielDabord = true, salle = true) }
        page.waitForIdle()
        assertFalse(seVoit())
        page.onNodeWithText("Passer").performClick()
        page.waitForIdle()
        assertTrue(seVoit())
    }

    @Test
    fun `sans l'effet, le fond habituel revient et le capteur s'arrete`() {
        var voulue by mutableStateOf(true)
        page.setContent { Application(modele, salle = voulue) }
        page.waitForIdle()
        assertEquals(true, seVoit())
        voulue = false
        page.waitForIdle()
        assertNull(trouverSalle(page.activity))
        assertFalse(capteurEcoute())
    }
}
