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

    /** Ce que l'écran doit montrer : `cap` compté depuis l'estrade, inclinaisons réelles. */
    private fun vue(cap: Number = 0, elevation: Number = 0, penche: Number = 0) =
        (doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, 0.0) * autourZ(cap) * autourX(90 + elevation.toDouble()) * autourZ(penche)).map { it.toFloat() }.toFloatArray()

    @Test
    fun `a l'ouverture, on est tourne vers l'estrade, a la vraie inclinaison du telephone`() {
        for (cap in listOf(0, 77, 200)) for (elevation in listOf(0, -45, 40)) for (penche in listOf(0, 25, -90)) {
            proche(vue(0, elevation, penche), Regard().suivre(telephone(cap, elevation, penche)))
        }
    }

    @Test
    fun `telephone presque a plat et penche de cote, le haut de l'ecran va vers l'estrade`() {
        for (elevation in listOf(-85, -70, -55, 55, 70)) for (penche in listOf(-90, -40, 25, 90)) {
            val vue = Regard().suivre(telephone(77, elevation, penche))
            // Le bord bas de l'écran est parallèle à l'estrade, et l'inclinaison est la vraie.
            assertEquals(0f, vue[6], 1e-3f)
            assertTrue(vue[0] > 0)
            assertEquals(sin(rad(elevation)).toFloat(), vue.regard()[1], 1e-3f)
        }
    }

    @Test
    fun `telephone a plat, on voit le sol, et au-dessus de soi le plafond`() {
        for (cap in listOf(0, 77, 200)) for (elevation in listOf(-90, -85, 85, 90)) {
            proche(vue(0, elevation), Regard().suivre(telephone(cap, elevation)))
        }
        proche(floatArrayOf(0f, -1f, 0f), Regard().suivre(telephone(30, -90)).regard())
        proche(floatArrayOf(0f, 1f, 0f), Regard().suivre(telephone(30, 90)).regard())
    }

    @Test
    fun `telephone pose de travers a l'ouverture, l'estrade est devant soi quand on le prend en main`() {
        for (tour in listOf(90, -90, 180)) {
            val regard = Regard()
            regard.suivre(telephone(30, -88))
            regard.suivre(telephone(30 + tour, -80))
            proche(vue(0, -40), regard.suivre(telephone(30 + tour, -40)))
            // Une fois en main, la salle ne se recale plus.
            proche(vue(-50, 10), regard.suivre(telephone(30 + tour - 50, 10)))
            regard.suivre(telephone(30 + tour - 50, -88))
            proche(vue(-70, 0), regard.suivre(telephone(30 + tour - 70, 0)))
        }
    }

    @Test
    fun `tourner sur soi tourne la salle d'autant, meme telephone incline`() {
        for (elevation in listOf(0, -45, -80)) for (angle in listOf(1, 30, 90, 180)) {
            val regard = Regard()
            regard.suivre(telephone(40, elevation))
            proche(vue(-angle, elevation), regard.suivre(telephone(40 - angle, elevation)))
        }
    }

    @Test
    fun `lever le telephone leve le regard d'autant`() {
        for (depart in listOf(0, -45, -90, 60)) {
            val regard = Regard()
            regard.suivre(telephone(120, depart))
            proche(vue(0, depart + 30), regard.suivre(telephone(120, depart + 30)))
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
        proche(vue(0, -30), vue)
    }

    @Test
    fun `recentrer ramene face a l'estrade`() {
        val regard = Regard()
        regard.suivre(telephone(0))
        regard.suivre(telephone(130, 20))
        regard.recentrer()
        proche(vue(0, 20), regard.suivre(telephone(130, 20)))
        proche(vue(-90, 20), regard.suivre(telephone(40, 20)))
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
