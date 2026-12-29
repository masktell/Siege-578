package fr.siege578.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import fr.siege578.domaine.Accord
import fr.siege578.donnees.Choix
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.scrutinJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La salle est remplacée par du blanc : en mode sombre, un texte posé à nu dessus ne se lirait pas. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class TextesSurLaSalleTest {
    @get:Rule
    val page = createAndroidComposeRule<ComponentActivity>()

    private fun surBlanc(contenu: @Composable () -> Unit) = page.setContent {
        ThemeSiege578 {
            CompositionLocalProvider(LocalSalle provides true) {
                Box(Modifier.fillMaxSize().background(Color.White)) { contenu() }
            }
        }
    }

    private fun peindre(): Bitmap {
        page.waitForIdle()
        val decor = page.activity.window.decorView
        val image = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        page.runOnUiThread { decor.draw(Canvas(image)) }
        return image
    }

    /** Les textes dont le coin, vide de toute lettre, montre encore le blanc de la salle. */
    private fun textesANu(): List<String> {
        val image = peindre()
        val textes = page.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(textes.isNotEmpty())
        return textes.filter { n ->
            val b = n.boundsInWindow
            b.width > 2 && b.height > 2 && image.getColor(b.left.toInt() + 1, b.top.toInt() + 1).luminance() > 0.9f
        }.map { n -> n.config.getOrNull(SemanticsProperties.Text).toString() }
    }

    private val etat = EtatApp(
        charge = true, votes = mapOf("V1" to Choix.POUR), lois = listOf(LoiVotes("L1", "Le logement", listOf(FORMAT.decodeFromString<Scrutin>(scrutinJson("V1"))))), accords = listOf(Accord("PO1", 1, 1)),
        groupes = mapOf("PO1" to GroupeEntite("PO1", "Groupe Alpha", "ALPHA", "#AA0000")),
    )

    @Test
    fun `le bilan, avec son explication ouverte`() {
        surBlanc { EcranTableau(etat, {}) }
        page.onNodeWithText("Comment c’est calculé ?").performScrollTo().performClick()
        assertEquals(emptyList<String>(), textesANu())
    }

    @Test
    fun `le direct, sans connexion`() {
        surBlanc { EcranDirect(Lecture.Echec("Pas de connexion."), {}) {} }
        assertEquals(emptyList<String>(), textesANu())
        // Une action en couleur a besoin d'un vrai panneau : l'ombre seule ne suffit pas.
        val b = page.onNodeWithText("Réessayer").fetchSemanticsNode().boundsInWindow
        assertEquals(COULEURS_SOMBRES.surfaceContainer.toArgb(), peindre().getPixel(b.center.x.toInt(), b.top.toInt() + 8))
    }

    @Test
    fun `la recherche, avant et pendant la saisie`() {
        surBlanc { EcranRecherche(etat, {}, {}) }
        assertEquals(emptyList<String>(), textesANu())
        page.onNode(hasSetTextAction()).performClick()
        page.mainClock.advanceTimeBy(1000)
        assertEquals(emptyList<String>(), textesANu())
    }

    @Test
    fun `une page vide`() {
        surBlanc { Vide("Rien ici.", "Continuer" to {}, "Autre" to {}) }
        assertEquals(emptyList<String>(), textesANu())
    }
}
