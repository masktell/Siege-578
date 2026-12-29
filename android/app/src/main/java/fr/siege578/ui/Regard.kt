package fr.siege578.ui

import kotlin.math.hypot

// Matrices 3 × 3 rangées par lignes.
private fun produit(a: FloatArray, b: FloatArray) =
    FloatArray(9) { a[it / 3 * 3] * b[it % 3] + a[it / 3 * 3 + 1] * b[3 + it % 3] + a[it / 3 * 3 + 2] * b[6 + it % 3] }

private fun transposee(a: FloatArray) = FloatArray(9) { a[it % 3 * 3 + it / 3] }

/** Orientation de l'écran d'après celle du téléphone ; `quarts` : `Display.rotation`. */
fun tournerEcran(telephone: FloatArray, quarts: Int): FloatArray {
    val (c, s) = listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)[quarts.mod(4)]
    return produit(telephone, floatArrayOf(c, s, 0f, -s, c, 0f, 0f, 0f, 1f))
}

/**
 * Tourne la vue dans la salle exactement comme le téléphone dans le monde réel, à partir de la vue face à l'estrade.
 * Écran : x à droite, y en haut, z vers les yeux. Monde : z en haut. Salle : y en haut, -z vers l'estrade.
 */
class Regard {
    private var salle: FloatArray? = null
    private var depart = FloatArray(9)

    /** `ecran` : passage de l'écran au monde réel. Rend le passage de l'écran à la salle. */
    fun suivre(ecran: FloatArray): FloatArray {
        val versSalle = salle ?: versSalle(ecran).also {
            salle = it
            depart = transposee(produit(it, ecran))
        }
        return produit(produit(versSalle, ecran), depart)
    }

    /** La prochaine mesure redevient la vue face à l'estrade. */
    fun recentrer() {
        salle = null
    }

    /** Du monde à la salle : la verticale reste verticale, et l'estrade est droit devant. */
    private fun versSalle(ecran: FloatArray): FloatArray {
        // Devant soi : à l'équerre du bord horizontal de l'écran, même s'il fait face au sol ou au plafond.
        var x = -ecran[3]
        var y = ecran[0]
        // Téléphone tenu de côté, ce bord est vertical : l'écran, lui, fait face à l'horizon.
        if (hypot(x, y) < 0.3f || x * -ecran[2] + y * -ecran[5] < -0.1f) {
            x = -ecran[2]
            y = -ecran[5]
        }
        val n = hypot(x, y)
        x /= n
        y /= n
        return floatArrayOf(y, -x, 0f, 0f, 0f, 1f, -x, -y, 0f)
    }
}
