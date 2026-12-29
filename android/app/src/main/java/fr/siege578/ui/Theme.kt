package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import fr.siege578.donnees.Categorie
import fr.siege578.donnees.Choix

/** Vrai : couleurs claires. Tout l'affichage suit aussitôt. */
var modeClair by mutableStateOf(false)

/** Salle de supervision : nuit bleutée, traits fins, un seul accent cyan. */
val COULEURS_SOMBRES = darkColorScheme(
    primary = Color(0xFF43D9E8), onPrimary = Color(0xFF00242B),
    primaryContainer = Color(0xFF0E3A46), onPrimaryContainer = Color(0xFFB8F3FA),
    secondaryContainer = Color(0xFF16263F), onSecondaryContainer = Color(0xFFDCE8F7),
    background = Color(0xFF070C16), onBackground = Color(0xFFDCE8F7),
    surface = Color(0xFF070C16), onSurface = Color(0xFFDCE8F7),
    surfaceContainer = Color(0xFF0E1728), surfaceContainerHigh = Color(0xFF14203A), surfaceContainerHighest = Color(0xFF1A2945),
    surfaceVariant = Color(0xFF1A2945), onSurfaceVariant = Color(0xFF93A7C2),
    inversePrimary = Color(0xFF43D9E8), inverseSurface = Color(0xFF1A2945), inverseOnSurface = Color(0xFFDCE8F7),
    outline = Color(0xFF50678A), outlineVariant = Color(0xFF20314F),
)

/** La même salle en plein jour : papier bleuté, encre nuit, cyan foncé pour rester lisible. */
val COULEURS_CLAIRES = lightColorScheme(
    primary = Color(0xFF00687A), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFF5), onPrimaryContainer = Color(0xFF00363F),
    secondaryContainer = Color(0xFFD8E4F4), onSecondaryContainer = Color(0xFF14213A),
    background = Color(0xFFF3F6FB), onBackground = Color(0xFF14213A),
    surface = Color(0xFFF3F6FB), onSurface = Color(0xFF14213A),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE8EFF8), surfaceContainerHighest = Color(0xFFDFE8F3),
    surfaceVariant = Color(0xFFDFE8F3), onSurfaceVariant = Color(0xFF4A5B75),
    inversePrimary = Color(0xFF43D9E8), inverseSurface = Color(0xFF1A2945), inverseOnSurface = Color(0xFFDCE8F7),
    outline = Color(0xFF7488A5), outlineVariant = Color(0xFFC5D2E3),
)

/** Part du fond posée sur la salle des séances pour que les textes restent lisibles. */
const val VOILE_SOMBRE = 0.5f
const val VOILE_CLAIR = 0.6f
/** Clarté qu'un blanc de la salle ne dépasse pas, avant le voile. */
const val PLAFOND = 0.75f

private fun selonMode(sombre: Long, clair: Long, enClair: Boolean = modeClair) = Color(if (enClair) clair else sombre)

val VERT get() = couleurChoix(Choix.POUR)
val ROUGE get() = couleurChoix(Choix.CONTRE)
/** Contre une mesure jugée insuffisante, sans être contre l'idée. */
val AMBRE = Color(0xFFFFC46B)
val ETEINT get() = couleurChoix(null)
/** Fond des passages importants d'une fiche, sous un `TEXTE_FORT`. */
val SURLIGNEUR get() = selonMode(0xFF34508A, 0xFFC9DBFF)
val TEXTE_FORT get() = selonMode(0xFFFFFFFF, 0xFF0B1B33)

/** Partout le même code : vert pour, rouge contre, gris abstention. Nul : pas de vote. */
fun couleurChoix(choix: Choix?, clair: Boolean = modeClair): Color = when (choix) {
    Choix.POUR -> selonMode(0xFF6FE3A5, 0xFF0B7040, clair)
    Choix.CONTRE -> selonMode(0xFFFF8A94, 0xFFB3243A, clair)
    Choix.ABSTENTION -> selonMode(0xFFB4BFCE, 0xFF566275, clair)
    null -> selonMode(0xFF2B3C5A, 0xFFCBD6E4, clair)
}

/** Huit teintes que les daltoniens distinguent aussi entre voisines, sur les deux fonds. */
fun couleurCategorie(categorie: Categorie): Color = when (categorie) {
    Categorie.SANTE -> Color(0xFF338CED)
    Categorie.ECONOMIE -> Color(0xFFE76624)
    Categorie.LOGEMENT -> Color(0xFF00A888)
    Categorie.FAMILLE -> Color(0xFFD28E05)
    Categorie.ENVIRONNEMENT -> Color(0xFFE24D8B)
    Categorie.ECOLE -> Color(0xFF0AAC23)
    Categorie.JUSTICE -> Color(0xFF9887EF)
    Categorie.ETAT -> Color(0xFFEB6263)
    Categorie.AUTRE -> Color(0xFF6B7C96)
}

/** Chiffres de tableau de bord. */
val CHIFFRES = FontFamily.Monospace

@Composable
fun ThemeSiege578(contenu: @Composable () -> Unit) {
    val couleurs = if (modeClair) COULEURS_CLAIRES else COULEURS_SOMBRES
    MaterialTheme(colorScheme = couleurs) { Quadrillage(couleurs, contenu) }
}

@Composable
private fun Quadrillage(couleurs: ColorScheme, contenu: @Composable () -> Unit) =
    Surface(Modifier.fillMaxSize().drawBehind {
        drawRect(couleurs.background)
        val pas = 28.dp.toPx()
        val trait = couleurs.primary.copy(alpha = 0.035f)
        for (i in 0..(size.width / pas).toInt()) drawLine(trait, Offset(i * pas, 0f), Offset(i * pas, size.height))
        for (i in 0..(size.height / pas).toInt()) drawLine(trait, Offset(0f, i * pas), Offset(size.width, i * pas))
    }, color = Color.Transparent, contentColor = couleurs.onBackground, content = contenu)

private val COULEUR = Regex("#[0-9A-Fa-f]{6}")

/** Couleur « #RRGGBB » d'un groupe, éclaircie ou assombrie si elle se perdrait sur le fond ; gris si elle est illisible. */
fun couleurGroupe(texte: String?, clair: Boolean = modeClair): Color {
    if (texte == null || !COULEUR.matches(texte)) return Color(0xFF8D949A)
    val couleur = Color(0xFF000000 or texte.drop(1).toLong(16))
    return when {
        clair -> if (couleur.luminance() > 0.5f) lerp(couleur, Color.Black, 0.3f) else couleur
        couleur.luminance() < 0.12f -> lerp(couleur, Color.White, 0.35f)
        else -> couleur
    }
}
