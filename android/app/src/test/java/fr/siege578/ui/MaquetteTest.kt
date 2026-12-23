package fr.siege578.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import fr.siege578.donnees.Choix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val L = 1000f
private const val H = 640f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MaquetteTest {
    private val plan = lireSieges(ApplicationProvider.getApplicationContext())
    private val maquette = Maquette(plan)
    private val rouge = 0xFFFF0000.toInt()

    private fun projeter(vue: Vue) = maquette.projeter(vue, L, H) { rouge }

    private fun ecran(numero: Int): Offset = maquette.ecran(numero)

    @Test
    fun `de dessus, chaque siege garde sa place sur le plan officiel`() {
        projeter(Vue.DESSUS)
        val numeros = plan.keys.sorted()
        for ((a, b) in numeros.zip(numeros.drop(1) + numeros.first())) {
            val (pa, pb) = plan.getValue(a) to plan.getValue(b)
            if (pb.x - pa.x > 20) assertTrue("$a est à gauche de $b", ecran(a).x < ecran(b).x)
            if (pb.y - pa.y > 20) assertTrue("$a est au-dessus de $b", ecran(a).y < ecran(b).y)
        }
    }

    @Test
    fun `toucher un siege le trouve, toucher a cote ne trouve rien`() {
        projeter(Vue.DESSUS)
        for (numero in plan.keys) assertEquals(numero, maquette.siegeProche(ecran(numero), 20f, plan.keys))
        assertEquals(null, maquette.siegeProche(Offset(0f, 0f), 20f, plan.keys))
        assertEquals(null, maquette.siegeProche(ecran(331), 1f, setOf(332)))
    }

    @Test
    fun `la maquette tient dans le cadre sous tous les angles`() {
        for (lacet in listOf(-180f, -75f, 0f, 45f, 120f)) for (inclinaison in listOf(15f, 45f, 75f, 90f)) {
            projeter(Vue(lacet, inclinaison))
            assertTrue(maquette.nombre > 0)
            for (i in 0 until maquette.nombre step 2) {
                assertTrue(maquette.points[i] in -1f..L + 1f && maquette.points[i + 1] in -1f..H + 1f)
            }
        }
    }

    /** Vrai si un morceau de cette image du décor est dessiné. */
    private fun montre(zone: Zone) = (0 until maquette.nombre step 2).any {
        maquette.images[it] > zone.x && maquette.images[it] < zone.x + zone.l &&
            maquette.images[it + 1] > zone.y && maquette.images[it + 1] < zone.y + zone.h
    }

    @Test
    fun `de dessus, aucun mur ne cache les sieges`() {
        projeter(Vue.DESSUS)
        assertTrue(Zone.entries.filter { it.mur }.none(::montre))
    }

    @Test
    fun `on voit le mur du fond, jamais celui qui est devant soi`() {
        projeter(Vue(0f, 30f))
        assertTrue(montre(Zone.GALERIE) && montre(Zone.HORLOGE) && montre(Zone.BALCON))
        assertTrue(!montre(Zone.NICHES) && !montre(Zone.TENTURE))
        projeter(Vue(180f, 30f))
        assertTrue(montre(Zone.NICHES) && montre(Zone.TENTURE) && montre(Zone.TRIBUNE))
        assertTrue(!montre(Zone.HORLOGE))
    }

    @Test
    fun `a l'ouverture, chaque siege reste visible et se laisse toucher`() {
        projeter(Vue.TROIS_QUARTS)
        assertTrue(montre(Zone.GALERIE) && montre(Zone.HORLOGE))
        for (numero in plan.keys) assertEquals(numero, maquette.siegeProche(ecran(numero), 20f, plan.keys))
    }

    @Test
    fun `chaque image du decor tient dans la planche`() {
        // Le simulateur ne décode pas le WebP : largeur et hauteur sont écrites dans son en-tête.
        val octets = ApplicationProvider.getApplicationContext<Context>().assets.open("decor.webp").use { it.readBytes() }
        assertEquals("VP8 ", octets.decodeToString(12, 16))
        fun taille(i: Int) = (octets[i].toInt() and 0xFF) or ((octets[i + 1].toInt() and 0x3F) shl 8)
        for (zone in Zone.entries) assertTrue(zone.name, zone.x + zone.l <= taille(26) && zone.y + zone.h <= taille(28))
    }

    @Test
    fun `de face, les rangees du fond sont plus hautes`() {
        projeter(Vue(0f, 18f))
        val milieu = plan.filterValues { kotlin.math.abs(it.x - 422f) < 25f }.entries.sortedBy { it.value.y }
        assertTrue(ecran(milieu.first().key).y < ecran(milieu.last().key).y)
    }

    @Test
    fun `les faces cachees ne sont pas dessinees`() {
        for (vue in listOf(Vue.DESSUS, Vue.TROIS_QUARTS, Vue(30f, 30f), Vue(-75f, 18f))) {
            projeter(vue)
            val part = maquette.nombre.toFloat() / maquette.points.size
            assertTrue("$vue : $part", part in 0.2f..0.75f)
        }
    }

    @Test
    fun `chaque siege prend la couleur demandee, plus ou moins eclairee`() {
        projeter(Vue(20f, 40f))
        val rouges = maquette.teintes.take(maquette.nombre / 2).filter { it and 0xFFFF == 0 }
        assertTrue(rouges.size >= 582 * 6)
        assertTrue(rouges.distinct().size > 1)
    }

    @Test
    fun `glisser le doigt incline et tourne, sans passer sous le sol`() {
        val vue = Vue.DESSUS.glisser(Offset(-40f, -120f))
        assertTrue(vue.inclinaison < 90f && vue.lacet > 0f)
        assertEquals(15f, Vue.DESSUS.glisser(Offset(0f, -9999f)).inclinaison)
        assertEquals(Vue.DESSUS, Vue.DESSUS.glisser(Offset(0f, 500f)))
        assertTrue(Vue.DESSUS.glisser(Offset(-700f, -120f)).lacet > 180f)
    }

    @Test
    fun `relacher presque a plat remet la vue de dessus`() {
        assertEquals(Vue.DESSUS, Vue(7f, 84f).relacher())
        assertEquals(Vue.DESSUS, Vue(354f, 88f).relacher())
        for (vue in listOf(Vue(7f, 60f), Vue(90f, 90f), Vue(0f, 90f, zoom = 2f))) assertEquals(vue, vue.relacher())
    }

    @Test
    fun `ecarter deux doigts agrandit autour d'eux, dans des limites`() {
        val point = Offset(300f, 200f)
        projeter(Vue.DESSUS)
        val siege = maquette.siegeProche(point, 200f, plan.keys)!!
        val avant = ecran(siege)
        projeter(Vue.DESSUS.pincer(2f, avant, Offset.Zero, L, H))
        assertEquals(avant.x, ecran(siege).x, 1f)
        assertEquals(avant.y, ecran(siege).y, 1f)
        assertEquals(4f, Vue.DESSUS.pincer(99f, point, Offset.Zero, L, H).zoom)
        assertEquals(Vue.DESSUS, Vue.DESSUS.pincer(2f, point, Offset.Zero, L, H).pincer(0.1f, Offset.Zero, Offset(50f, 0f), L, H))
    }

    @Test
    fun `un non-votant garde le velours de la salle, les trois votes s'en distinguent`() {
        val couleurs = (Choix.entries + null).map(::couleurSiege)
        assertEquals(4, couleurs.distinct().size)
        fun clarte(c: Int) = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
        assertTrue(couleurs.dropLast(1).all { clarte(it) > 2 * clarte(couleurs.last()) })
    }
}
