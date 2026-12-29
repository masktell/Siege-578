package fr.siege578.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

private val IDENTITE = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

/**
 * Monde réel : z vers le haut. Écran : x à droite, y en haut, z vers les yeux.
 * Salle : x à droite, y en haut, -z vers l'estrade.
 */
class RegardTest {
    private fun rad(degres: Number) = degres.toDouble() * PI / 180

    private fun autourX(degres: Number) = rad(degres).let { doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(it), -sin(it), 0.0, sin(it), cos(it)) }
    private fun autourZ(degres: Number) = rad(degres).let { doubleArrayOf(cos(it), -sin(it), 0.0, sin(it), cos(it), 0.0, 0.0, 0.0, 1.0) }

    private operator fun DoubleArray.times(b: DoubleArray) =
        DoubleArray(9) { i -> (0..2).sumOf { this[i / 3 * 3 + it] * b[it * 3 + i % 3] } }

    /** Téléphone tenu face à soi : `cap` vers la gauche, `elevation` du regard, `penche` sur le côté gauche. */
    private fun telephone(cap: Number = 0, elevation: Number = 0, penche: Number = 0) =
        (autourZ(cap) * autourX(90 + elevation.toDouble()) * autourZ(penche)).map { it.toFloat() }.toFloatArray()

    /** Où regarde le milieu de l'écran, dans la salle. */
    private fun FloatArray.regard() = floatArrayOf(-this[2], -this[5], -this[8])

    private fun FloatArray.angle() = acos(((this[0] + this[4] + this[8] - 1) / 2).toDouble().coerceIn(-1.0, 1.0)) * 180 / PI

    private fun proche(attendu: FloatArray, obtenu: FloatArray, ecart: Float = 1e-3f) = assertArrayEquals(attendu, obtenu, ecart)

    @Test
    fun `a l'ouverture, on fait face a l'estrade quelle que soit la position du telephone`() {
        for (cap in listOf(0, 77, 200)) for (elevation in listOf(0, -45, -90, 60, 90)) for (penche in listOf(0, 25, -90)) {
            proche(IDENTITE, Regard().suivre(telephone(cap, elevation, penche)))
        }
    }

    @Test
    fun `tourner sur soi tourne la salle d'autant, meme telephone incline`() {
        for (elevation in listOf(0, -45, -80)) for (angle in listOf(1, 30, 90, 180)) {
            val regard = Regard()
            regard.suivre(telephone(40, elevation))
            val vue = regard.suivre(telephone(40 - angle, elevation))
            assertEquals(angle.toDouble(), vue.angle(), 0.05)
            // Vers la droite, à hauteur d'horizon.
            proche(floatArrayOf(sin(rad(angle)).toFloat(), 0f, -cos(rad(angle)).toFloat()), vue.regard())
            // La verticale de la salle reste verticale.
            proche(floatArrayOf(0f, 1f, 0f), floatArrayOf(vue[1], vue[4], vue[7]))
        }
    }

    @Test
    fun `lever le telephone leve le regard d'autant`() {
        for (depart in listOf(0, -45, -90, 60)) {
            val regard = Regard()
            regard.suivre(telephone(120, depart))
            val vue = regard.suivre(telephone(120, depart + 30))
            proche(floatArrayOf(0f, 0.5f, -cos(rad(30)).toFloat()), vue.regard())
        }
    }

    @Test
    fun `pencher le telephone penche l'image d'autant, sans changer le regard`() {
        val regard = Regard()
        regard.suivre(telephone(10))
        val vue = regard.suivre(telephone(10, penche = 20))
        assertEquals(20.0, vue.angle(), 0.05)
        proche(floatArrayOf(0f, 0f, -1f), vue.regard())
        assertTrue("le haut de l'écran part à gauche", vue[1] < 0)
    }

    @Test
    fun `un tour complet par pas d'un degre revient au depart`() {
        val regard = Regard()
        regard.suivre(telephone(0, -30))
        var vue = IDENTITE
        for (cap in 1..360) vue = regard.suivre(telephone(cap, -30))
        assertTrue(abs(vue.regard()[0]) < sin(rad(0.01)) + 1e-5)
        proche(IDENTITE, vue)
    }

    @Test
    fun `recentrer ramene face a l'estrade`() {
        val regard = Regard()
        regard.suivre(telephone(0))
        regard.suivre(telephone(130, 20))
        regard.recentrer()
        proche(IDENTITE, regard.suivre(telephone(130, 20)))
        proche(floatArrayOf(1f, 0f, 0f), regard.suivre(telephone(40, 20)).regard())
    }

    @Test
    fun `ecran passe en paysage, la salle reste droite`() {
        val regard = Regard()
        regard.suivre(tournerEcran(telephone(0), 0))
        // Un quart de tour vers la gauche : Android tourne l'affichage dans l'autre sens (ROTATION_90).
        proche(IDENTITE, regard.suivre(tournerEcran(telephone(0, penche = 90), 1)))
        proche(IDENTITE, regard.suivre(tournerEcran(telephone(0, penche = 180), 2)))
        proche(IDENTITE, regard.suivre(tournerEcran(telephone(0, penche = -90), 3)))
    }
}
