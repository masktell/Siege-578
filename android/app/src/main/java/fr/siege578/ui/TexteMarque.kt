package fr.siege578.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val MARQUE = Regex("""\*\*|==""")

/** Texte d'une fiche : « **…** » en gras, « ==…== » en chiffre mis en avant et jamais coupé de son unité. */
fun lireMarques(texte: String, chiffre: Color): AnnotatedString = buildAnnotatedString {
    var gras = false
    var enChiffre = false
    var debut = 0
    fun ecrire(fin: Int) {
        val morceau = texte.substring(debut, fin)
        when {
            enChiffre -> withStyle(SpanStyle(color = chiffre, fontWeight = FontWeight.Black)) { append(morceau.replace(' ', '\u00A0')) }
            gras -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(morceau) }
            else -> append(morceau)
        }
    }
    for (marque in MARQUE.findAll(texte)) {
        ecrire(marque.range.first)
        if (marque.value == "==") enChiffre = !enChiffre else gras = !gras
        debut = marque.range.last + 1
    }
    ecrire(texte.length)
}

@Composable
fun texteMarque(texte: String): AnnotatedString = lireMarques(texte, MaterialTheme.colorScheme.primary)
