package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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

/** Salle de supervision : nuit bleutée, traits fins, un seul accent cyan. Toujours sombre. */
private val COULEURS = darkColorScheme(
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

val VERT = Color(0xFF6FE3A5)
val ROUGE = Color(0xFFFF8A94)
/** Contre une mesure jugée insuffisante, sans être contre l'idée. */
val AMBRE = Color(0xFFFFC46B)
val GRIS = Color(0xFFB4BFCE)
val ETEINT = Color(0xFF2B3C5A)
/** Fond des passages importants d'une fiche, sous un texte blanc. */
val SURLIGNEUR = Color(0xFF34508A)

/** Partout le même code : vert pour, rouge contre, gris abstention. Nul : pas de vote. */
fun couleurChoix(choix: Choix?): Color = when (choix) {
    Choix.POUR -> VERT
    Choix.CONTRE -> ROUGE
    Choix.ABSTENTION -> GRIS
    null -> ETEINT
}

/** Huit teintes que les daltoniens distinguent aussi entre voisines, sur le fond sombre. */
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
fun ThemeSiege578(contenu: @Composable () -> Unit) = MaterialTheme(colorScheme = COULEURS) {
    Surface(Modifier.fillMaxSize().drawBehind {
        drawRect(COULEURS.background)
        val pas = 28.dp.toPx()
        val trait = COULEURS.primary.copy(alpha = 0.035f)
        for (i in 0..(size.width / pas).toInt()) drawLine(trait, Offset(i * pas, 0f), Offset(i * pas, size.height))
        for (i in 0..(size.height / pas).toInt()) drawLine(trait, Offset(0f, i * pas), Offset(size.width, i * pas))
    }, color = Color.Transparent, contentColor = COULEURS.onBackground, content = contenu)
}

private val COULEUR = Regex("#[0-9A-Fa-f]{6}")

/** Couleur « #RRGGBB » d'un groupe, éclaircie si elle se perdrait sur le fond ; gris si elle est illisible. */
fun couleurGroupe(texte: String?): Color {
    if (texte == null || !COULEUR.matches(texte)) return Color(0xFF8D949A)
    val couleur = Color(0xFF000000 or texte.drop(1).toLong(16))
    return if (couleur.luminance() < 0.12f) lerp(couleur, Color.White, 0.35f) else couleur
}
