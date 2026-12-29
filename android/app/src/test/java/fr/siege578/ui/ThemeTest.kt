package fr.siege578.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import fr.siege578.donnees.Choix
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    @After
    fun remettreSombre() {
        modeClair = false
    }

    private fun contraste(a: Color, b: Color): Float {
        val (sombre, clair) = listOf(a.luminance(), b.luminance()).sorted()
        return (clair + 0.05f) / (sombre + 0.05f)
    }

    /** 4,5 : le minimum recommandé pour lire un texte sans effort (WCAG, niveau AA). */
    private fun lisible(nom: String, texte: Color, fond: Color, minimum: Float = 4.5f) =
        contraste(texte, fond).let { assertTrue("$nom, clair = $modeClair : $it", it >= minimum) }

    @Test
    fun `tous les textes se lisent dans les deux modes`() {
        for (clair in listOf(false, true)) {
            modeClair = clair
            val c = if (clair) COULEURS_CLAIRES else COULEURS_SOMBRES
            for (fond in listOf(c.background, c.surfaceContainer, c.surfaceContainerHigh)) {
                lisible("texte", c.onSurface, fond)
                lisible("texte discret", c.onSurfaceVariant, fond)
                lisible("accent", c.primary, fond)
                lisible("passage fort", TEXTE_FORT, fond)
                for (choix in Choix.entries) lisible("$choix", couleurChoix(choix), fond)
            }
            for (choix in Choix.entries) {
                lisible("bouton $choix", c.onPrimary, couleurChoix(choix))
                val panneau = couleurChoix(choix).copy(alpha = 0.16f).compositeOver(c.surfaceContainer)
                lisible("$choix sur son panneau", couleurChoix(choix), panneau)
                lisible("texte discret sur $choix", c.onSurfaceVariant, panneau)
            }
            lisible("bouton", c.onPrimary, c.primary)
            lisible("chiffre", c.primary, c.primaryContainer)
            lisible("bouton choisi", c.onPrimaryContainer, c.primaryContainer)
            lisible("surligné", TEXTE_FORT, SURLIGNEUR)
        }
    }

    @Test
    fun `les textes se lisent sur la salle, meme devant un marbre blanc ou un recoin noir`() {
        for (clair in listOf(false, true)) {
            modeClair = clair
            val c = if (clair) COULEURS_CLAIRES else COULEURS_SOMBRES
            // Le pire endroit de la salle : le plus proche du texte.
            val pire = if (clair) Color.Black else Color.White
            val ombre = c.background.copy(alpha = OMBRE).compositeOver(pire)
            lisible("texte", c.onBackground, ombre)
            // Seulement le nom de l'application, en grand, et l'icône du menu.
            lisible("couleur principale", c.primary, ombre, 3f)
        }
    }

    @Test
    fun `une couleur de groupe ne se perd ni sur le fond sombre ni sur le clair`() {
        assertTrue(couleurGroupe("#000040", clair = false).luminance() > Color(0xFF000040).luminance())
        assertTrue(couleurGroupe("#FFEE00", clair = true).luminance() < Color(0xFFFFEE00).luminance())
        assertEquals(Color(0xFFAA0000), couleurGroupe("#AA0000", clair = true))
    }

    @Test
    fun `les sieges de l'hemicycle gardent leurs couleurs dans les deux modes`() {
        val sombres = Choix.entries.map(::couleurSiege)
        modeClair = true
        assertEquals(sombres, Choix.entries.map(::couleurSiege))
    }
}
