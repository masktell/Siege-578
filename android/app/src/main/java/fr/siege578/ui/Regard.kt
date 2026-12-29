package fr.siege578.ui

import kotlin.math.hypot

// Matrices 3 × 3 rangées par lignes.
private fun produit(a: FloatArray, b: FloatArray) =
    FloatArray(9) { a[it / 3 * 3] * b[it % 3] + a[it / 3 * 3 + 1] * b[3 + it % 3] + a[it / 3 * 3 + 2] * b[6 + it % 3] }

/** Orientation de l'écran d'après celle du téléphone ; `quarts` : `Display.rotation`. */
fun tournerEcran(telephone: FloatArray, quarts: Int): FloatArray {
    val (c, s) = listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)[quarts.mod(4)]
    return produit(telephone, floatArrayOf(c, s, 0f, -s, c, 0f, 0f, 0f, 1f))
}

/**
 * Montre la salle comme si le téléphone y était : même inclinaison que dans le monde réel, même rotation.
 * Seule la direction de départ est choisie : l'estrade est devant soi à la première mesure.
 * Écran : x à droite, y en haut, z vers les yeux. Monde : z en haut. Salle : y en haut, -z vers l'estrade.
 */
class Regard {
    private var salle: FloatArray? = null
    /** Vrai tant que le téléphone, à plat au départ, n'a pas été pris en main : l'avant n'est pas encore sûr. */
    private var pose = false

    /** `ecran` : passage de l'écran au monde réel. Rend le passage de l'écran à la salle. */
    fun suivre(ecran: FloatArray): FloatArray {
        val horizon = hypot(ecran[2], ecran[5])
        if (salle == null) pose = horizon < A_PLAT
        else if (pose && horizon > EN_MAIN) {
            pose = false
            salle = null
        }
        return produit(salle ?: versSalle(ecran).also { salle = it }, ecran)
    }

    /** À la prochaine mesure, l'estrade sera de nouveau devant soi. */
    fun recentrer() {
        salle = null
    }

    /** Du monde à la salle : la verticale reste verticale, et l'estrade est droit devant. */
    private fun versSalle(ecran: FloatArray): FloatArray {
        // Devant soi : là où l'écran regarde.
        var x = -ecran[2]
        var y = -ecran[5]
        // Plutôt vers le sol ou le plafond, le regard part du côté où le téléphone penche : à l'équerre du bas de l'écran.
        if (hypot(x, y) < COUCHE) {
            x = -ecran[3]
            y = ecran[0]
        }
        val n = hypot(x, y)
        x /= n
        y /= n
        return floatArrayOf(y, -x, 0f, 0f, 0f, 1f, -x, -y, 0f)
    }

    private companion object {
        /** Part horizontale du regard : à moins de 17° de la verticale, à plus de 30°, à moins de 40°. */
        const val A_PLAT = 0.3f
        const val EN_MAIN = 0.5f
        const val COUCHE = 0.64f
    }
}
