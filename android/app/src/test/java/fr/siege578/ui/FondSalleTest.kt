package fr.siege578.ui

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import android.app.ActivityManager
import android.content.pm.ConfigurationInfo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Un téléphone de test : OpenGL ES 3.0, et un capteur de rotation si on le demande. */
fun preparerTelephone(capteur: Boolean = true, openGl: Int = 0x30000): Sensor? {
    val contexte = ApplicationProvider.getApplicationContext<Context>()
    shadowOf(contexte.getSystemService(ActivityManager::class.java))
        .setDeviceConfigurationInfo(ConfigurationInfo().apply { reqGlEsVersion = openGl })
    if (!capteur) return null
    return ShadowSensor.newInstance(Sensor.TYPE_GAME_ROTATION_VECTOR)
        .also { shadowOf(contexte.getSystemService(SensorManager::class.java)).addSensor(it) }
}

fun capteurEcoute() =
    shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(SensorManager::class.java)).listeners.isNotEmpty()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FondSalleTest {
    @get:Rule
    val page = createAndroidComposeRule<ComponentActivity>()

    private val contexte get() = ApplicationProvider.getApplicationContext<Context>()
    private val capteurs get() = shadowOf(contexte.getSystemService(SensorManager::class.java))

    /** Le téléphone droit, tourné de `degres` vers la gauche autour de la verticale. */
    private fun mesurer(capteur: Sensor, degres: Double) {
        val (c, s) = cos(degres * PI / 360) to sin(degres * PI / 360)
        val r = cos(PI / 4)
        envoyer(capteur, floatArrayOf((c * r).toFloat(), (s * r).toFloat(), (s * r).toFloat(), (c * r).toFloat()))
    }

    private fun envoyer(capteur: Sensor, valeurs: FloatArray) =
        capteurs.sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(capteur).setValues(valeurs).build())

    @Test
    fun `la vue couvre 75 degres sur le grand cote, sans deformer l'image`() {
        val t = tan(37.5 * PI / 180).toFloat()
        assertArrayEquals(floatArrayOf(t / 2, t), champ(1000, 2000), 1e-5f)
        assertArrayEquals(floatArrayOf(t, t / 2), champ(2000, 1000), 1e-5f)
    }

    @Test
    fun `les six faces de la salle sont la`() {
        for (face in FACES) {
            // Une image WebP simple : la largeur puis la hauteur, sur 14 bits, après l'en-tête.
            val o = contexte.assets.open("salle/$face.webp").use { it.readBytes() }.copyOf(30).map { it.toInt() and 0xFF }
            fun nombre(i: Int) = (o[i] or (o[i + 1] shl 8)) and 0x3FFF
            assertEquals(face, 2048 to 2048, nombre(26) to nombre(28))
        }
    }

    @Test
    fun `chaque personne a sa place dans la video`() {
        val vignettes = lireVignettes(contexte)
        assertTrue(vignettes.size >= 10)
        for (v in vignettes) {
            assertEquals(1f, v.direction.fold(0f) { s, x -> s + x * x }, 1e-3f)
            assertTrue(v.place[0] >= 0 && v.place[1] >= 0 && v.place[0] < v.place[2] && v.place[1] < v.place[3] && v.place[2] <= 1 && v.place[3] <= 1)
        }
        assertTrue(contexte.assets.open("salle/personnes.mp4").use { it.available() } > 100_000)
    }

    @Test
    fun `une vignette garde son angle et reste droite`() {
        // Face à soi, puis à droite : la largeur est horizontale, la hauteur verticale.
        assertArrayEquals(floatArrayOf(-0.1f, 0.2f, -1f, 0.1f, 0.2f, -1f, -0.1f, -0.2f, -1f, 0.1f, -0.2f, -1f), coins(Vignette(floatArrayOf(0f, 0f, -1f), 0.1f, 0.2f, FloatArray(4))), 1e-5f)
        assertArrayEquals(floatArrayOf(1f, 0.2f, -0.1f, 1f, 0.2f, 0.1f, 1f, -0.2f, -0.1f, 1f, -0.2f, 0.1f), coins(Vignette(floatArrayOf(1f, 0f, 0f), 0.1f, 0.2f, FloatArray(4))), 1e-5f)
    }

    @Test
    fun `tourner le telephone de 30 degres tourne la vue de 30 degres`() {
        val capteur = preparerTelephone()!!
        var vue = FloatArray(9)
        val mouvement = Mouvement(page.activity) { vue = it }
        mouvement.reprendre()
        mesurer(capteur, 12.0)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), vue, 1e-3f)
        mesurer(capteur, -18.0)
        assertArrayEquals(floatArrayOf(0.5f, 0f, -0.866f), floatArrayOf(-vue[2], -vue[5], -vue[8]), 1e-3f)
        // De retour sur la page : de nouveau face à l'estrade.
        mouvement.arreter()
        mouvement.reprendre()
        mesurer(capteur, 100.0)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), vue, 1e-3f)
        mouvement.arreter()
    }

    @Test
    fun `la mesure vide envoyee par le telephone au reveil du capteur ne compte pas`() {
        val capteur = preparerTelephone()!!
        var vue: FloatArray? = null
        val mouvement = Mouvement(page.activity) { vue = it }
        mouvement.reprendre()
        envoyer(capteur, floatArrayOf(0f, 0f, 0f, 1f))
        assertNull(vue)
        mesurer(capteur, 180.0)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), vue, 1e-3f)
        mouvement.arreter()
    }

    @Test
    fun `le capteur ne sert que quand la salle se voit`() {
        preparerTelephone()
        var visible by mutableStateOf(true)
        page.setContent { FondSalle(visible) }
        page.waitForIdle()
        assertTrue(capteurEcoute())
        visible = false
        page.waitForIdle()
        assertFalse(capteurEcoute())
        visible = true
        page.waitForIdle()
        assertTrue(capteurEcoute())
        page.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertFalse(capteurEcoute())
        page.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(capteurEcoute())
    }

    @Test
    fun `sans capteur de rotation, la salle s'affiche quand meme`() {
        preparerTelephone(capteur = false)
        page.setContent { FondSalle(true) }
        page.waitForIdle()
        assertEquals(1, compterSalles(page.activity))
        assertFalse(trouverSalle(page.activity)!!.dessin.attendMesure)
    }

    @Test
    fun `sans OpenGL ES 3, le fond habituel reste`() {
        preparerTelephone(openGl = 0x20000)
        page.setContent { FondSalle(true) }
        page.waitForIdle()
        assertEquals(0, compterSalles(page.activity))
        assertFalse(capteurEcoute())
    }

    @Test
    fun `apres deux lancements sans aucun dessin, le fond habituel revient`() {
        preparerTelephone()
        repeat(2) { Lancements(contexte).commencer() }
        var montree by mutableStateOf(true)
        page.setContent { if (montree) FondSalle(true) }
        page.waitForIdle()
        assertEquals(0, compterSalles(page.activity))
        // La case des paramètres permet de réessayer.
        montree = false
        page.waitForIdle()
        Lancements(contexte).oublier()
        montree = true
        page.waitForIdle()
        assertEquals(1, compterSalles(page.activity))
    }

    @Test
    fun `quitter la page avant le premier dessin n'est pas une panne`() {
        preparerTelephone()
        page.setContent { FondSalle(true) }
        repeat(3) {
            page.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            page.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        }
        assertTrue(Lancements(contexte).permis)
        assertEquals(1, compterSalles(page.activity))
    }

    @Test
    fun `au retour, l'ancienne vue ne se montre pas avant la premiere mesure`() {
        val capteur = preparerTelephone()!!
        page.setContent { FondSalle(true) }
        page.waitForIdle()
        val dessin = trouverSalle(page.activity)!!.dessin
        assertTrue(dessin.attendMesure)
        mesurer(capteur, 40.0)
        assertFalse(dessin.attendMesure)
        page.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        page.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(dessin.attendMesure)
    }

    @Test
    fun `une panne d'affichage rend le fond habituel`() {
        preparerTelephone()
        page.setContent { FondSalle(true) }
        page.waitForIdle()
        trouverSalle(page.activity)!!.dessin.surPanne()
        page.waitForIdle()
        assertEquals(0, compterSalles(page.activity))
        assertFalse(capteurEcoute())
    }
}

private fun toutes(vue: android.view.View): Sequence<android.view.View> =
    sequenceOf(vue) + if (vue is android.view.ViewGroup) (0 until vue.childCount).asSequence().flatMap { toutes(vue.getChildAt(it)) } else emptySequence()

fun trouverSalle(activite: Activity) = toutes(activite.window.decorView).filterIsInstance<VueSalle>().firstOrNull()

private fun compterSalles(activite: Activity) = toutes(activite.window.decorView).count { it is VueSalle }
