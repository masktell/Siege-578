package fr.siege578.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.tan

/** Dans l'ordre des faces d'une texture cube. */
val FACES = listOf("px", "nx", "py", "ny", "pz", "nz")

/** Demi-tangentes de la vue, en largeur et en hauteur : 75° sur le grand côté, sans déformer l'image. */
fun champ(largeur: Int, hauteur: Int): FloatArray {
    val t = tan(37.5 * PI / 180).toFloat() / max(largeur, hauteur)
    return floatArrayOf(t * largeur, t * hauteur)
}

/** Une ou plusieurs personnes en mouvement : où les voir dans la salle, et leur `place` (gauche, haut, droite, bas ; de 0 à 1) dans la vidéo. */
class Vignette(val direction: FloatArray, val demiLargeur: Float, val demiHauteur: Float, val place: FloatArray)

fun lireVignettes(contexte: Context): List<Vignette> {
    val plan = JSONObject(contexte.assets.open("salle/personnes.json").bufferedReader().use { it.readText() }).getJSONArray("vignettes")
    fun nombres(o: JSONObject, nom: String) = o.getJSONArray(nom).let { l -> FloatArray(l.length()) { l.getDouble(it).toFloat() } }
    return (0 until plan.length()).map { plan.getJSONObject(it) }.map { v ->
        val demi = nombres(v, "demi")
        Vignette(nombres(v, "direction"), demi[0], demi[1], nombres(v, "place"))
    }
}

/** Les coins vus de l'œil : haut gauche, haut droit, bas gauche, bas droit. */
fun coins(v: Vignette): FloatArray {
    val (x, y, z) = v.direction
    val n = hypot(x, z)
    val droite = floatArrayOf(-z / n, 0f, x / n)
    val haut = floatArrayOf(-x * y / n, n, -z * y / n)
    return FloatArray(12) {
        val (cote, etage) = (if (it / 3 % 2 == 0) -v.demiLargeur else v.demiLargeur) to (if (it < 6) v.demiHauteur else -v.demiHauteur)
        v.direction[it % 3] + cote * droite[it % 3] + etage * haut[it % 3]
    }
}

/**
 * Lancements de la salle qui n'ont encore rien dessiné. Une panne d'OpenGL peut arrêter l'application sans qu'on puisse
 * l'attraper : après deux de suite, la salle ne se lance plus, pour que l'application s'ouvre toujours.
 */
class Lancements(contexte: Context) {
    private val memoire = contexte.getSharedPreferences("lancements-salle", Context.MODE_PRIVATE)
    val permis get() = memoire.getInt("sans-dessin", 0) < 2

    /** Écrit tout de suite : l'application peut s'arrêter juste après. */
    fun commencer() = memoire.edit(commit = true) { putInt("sans-dessin", memoire.getInt("sans-dessin", 0) + 1) }

    fun oublier() = memoire.edit { clear() }
}

/** Écoute la rotation du téléphone et donne, à chaque mesure, le passage de l'écran à la salle. */
class Mouvement(private val contexte: Context, private val onVue: (FloatArray) -> Unit) : SensorEventListener {
    private val capteurs = contexte.getSystemService(SensorManager::class.java)
    private val capteur = capteurs?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val regard = Regard()
    private val telephone = FloatArray(9)

    /** Faux si aucune mesure ne viendra. */
    fun reprendre(): Boolean {
        regard.recentrer()
        return capteur != null && capteurs?.registerListener(this, capteur, 10_000) == true
    }

    fun arreter() {
        capteurs?.unregisterListener(this)
    }

    override fun onSensorChanged(mesure: SensorEvent) {
        // À son réveil, le capteur envoie d'abord une position vide : à plat, sans aucune rotation.
        if ((0..2).all { mesure.values[it] == 0f }) return
        SensorManager.getRotationMatrixFromVector(telephone, mesure.values)
        onVue(regard.suivre(tournerEcran(telephone, ContextCompat.getDisplayOrDefault(contexte).rotation)))
    }

    override fun onAccuracyChanged(capteur: Sensor?, precision: Int) = Unit
}

/** La vidéo des personnes, muette et en boucle, tant que la salle se voit. À n'appeler que du fil principal. */
@OptIn(UnstableApi::class)
private class Boucle(private val contexte: Context) {
    private var joueur: ExoPlayer? = null
    private var toile: Surface? = null
    private var active = false

    fun peindreSur(surface: Surface?) {
        toile?.takeIf { it !== surface }?.release()
        toile = surface
        suivre()
    }

    fun activer(oui: Boolean) {
        active = oui
        suivre()
    }

    private fun suivre() {
        val surface = toile
        if (!active || surface == null) {
            joueur?.release()
            joueur = null
            return
        }
        val j = joueur ?: ExoPlayer.Builder(contexte).build().also {
            joueur = it
            it.repeatMode = Player.REPEAT_MODE_ONE
            it.volume = 0f
            it.addListener(object : Player.Listener {
                // Sans vidéo, les personnes restent immobiles : elles sont aussi dans l'image de la salle.
                override fun onPlayerError(error: PlaybackException) {
                    Log.w("Salle", "vidéo des personnes illisible", error)
                }
            })
            it.setMediaItem(MediaItem.fromUri("asset:///salle/personnes.mp4"))
            it.prepare()
            it.play()
        }
        j.setVideoSurface(surface)
    }
}

private const val ENTETE = "#version 300 es\n"

private const val SOMMETS_SALLE = """
layout(location = 0) in vec2 coin;
uniform mat3 vue;
uniform vec2 champ;
out vec3 dir;
void main() {
    dir = vue * vec3(coin * champ, -1.0);
    gl_Position = vec4(coin, 0.0, 1.0);
}"""

private const val SOMMETS_GENS = """
layout(location = 0) in vec3 lieu;
layout(location = 1) in vec4 place;
uniform mat3 vue;
uniform vec2 champ;
uniform mat4 cadrage;
out vec2 image;
out vec2 bord;
void main() {
    vec3 p = lieu * vue;
    gl_Position = vec4(p.xy / champ, 0.0, -p.z);
    image = (cadrage * vec4(place.x, 1.0 - place.y, 0.0, 1.0)).xy;
    bord = place.zw;
}"""

/** À l'ouverture, la salle sort peu à peu de la couleur du fond. */
private const val APPARAITRE = """
uniform vec3 couleurFond;
uniform float apparition;
vec3 apparaitre(vec3 c) { return mix(couleurFond, c, apparition); }
"""

private const val COULEUR_SALLE = """
precision highp float;
in vec3 dir;
uniform samplerCube salle;
out vec4 couleur;
$APPARAITRE
void main() { couleur = vec4(apparaitre(texture(salle, dir).rgb), 1.0); }"""

private const val COULEUR_GENS = """
precision highp float;
in vec2 image;
in vec2 bord;
uniform samplerExternalOES gens;
uniform float presence;
out vec4 couleur;
$APPARAITRE
void main() {
    vec2 b = smoothstep(0.0, 0.08, bord) * smoothstep(0.0, 0.08, 1.0 - bord);
    couleur = vec4(apparaitre(texture(gens, image).rgb), b.x * b.y * presence);
}"""

private fun tampon(valeurs: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(valeurs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(valeurs); position(0) }

private class Programme(sommets: String, couleurs: String) {
    val id = GLES30.glCreateProgram()

    init {
        for ((genre, texte) in listOf(GLES30.GL_VERTEX_SHADER to sommets, GLES30.GL_FRAGMENT_SHADER to couleurs)) {
            val s = GLES30.glCreateShader(genre)
            GLES30.glShaderSource(s, texte)
            GLES30.glCompileShader(s)
            GLES30.glAttachShader(id, s)
            GLES30.glDeleteShader(s)
        }
        GLES30.glLinkProgram(id)
        val lie = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, lie, 0)
        check(lie[0] == GLES30.GL_TRUE) { "programme OpenGL refusé : ${GLES30.glGetProgramInfoLog(id)}" }
    }

    fun lieu(nom: String) = GLES30.glGetUniformLocation(id, nom)
}

/** Dessine la salle, puis les personnes en mouvement par-dessus. Tout se passe sur le fil d'OpenGL, sauf mention contraire. */
class Dessin(private val vue: VueSalle, private val onPanne: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile private var orientation = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    @Volatile var couleurFond = Color.Black
    private val principal = Handler(Looper.getMainLooper())
    private var champ = champ(1, 1)
    private var salle: Programme? = null
    private var gens: Programme? = null
    private var cube = 0
    private var facesPretes = 0
    @Volatile private var apparition = 0L

    /** Jusqu'à quand attendre la première mesure du capteur ; nul : rien à attendre. */
    @Volatile private var limite = 0L
    val attendMesure get() = limite != 0L
    @Volatile private var film: SurfaceTexture? = null
    /** La vidéo a une nouvelle image. */
    @Volatile private var imagePrete = false
    private var filmId = 0
    private var presence = 0L
    private val cadrage = FloatArray(16)
    private var points = tampon(FloatArray(0))
    private var places = tampon(FloatArray(0))
    private var sommets = 0
    private val ecran = tampon(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))

    /** Compté à chaque nouveau contexte : les images lues pour l'ancien sont jetées. */
    @Volatile private var generation = 0

    /** Une face lue, à confier à OpenGL. */
    private class Face(val generation: Int, val place: Int, val image: Bitmap)

    // Quitter la page coupe OpenGL à tout moment : images et vidéo ne lui sont confiées que pendant un dessin.
    private val lancements = Lancements(vue.context)
    private var dessinee = false
    private val facesLues = ConcurrentLinkedQueue<Face>()

    /** L'ancienne vue ne se montre pas : la salle attend la première mesure, une demi-seconde au plus. */
    fun attendreMesure(oui: Boolean) {
        limite = if (oui) SystemClock.uptimeMillis() + 500 else 0
    }

    fun tourner(vers: FloatArray) {
        orientation = vers
        if (limite != 0L) montrer()
    }

    private fun montrer() {
        limite = 0
        apparition = SystemClock.uptimeMillis()
    }

    /** Une panne laisse le fond habituel. Peut venir de n'importe quel fil. */
    fun surPanne(cause: Throwable? = null) {
        Log.w("Salle", "salle non affichée", cause)
        principal.post(onPanne)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = essayer {
        val mienne = ++generation
        facesPretes = 0
        apparition = 0
        presence = 0
        salle = Programme(ENTETE + SOMMETS_SALLE, ENTETE + COULEUR_SALLE)
        val ids = IntArray(2)
        GLES30.glGenTextures(2, ids, 0)
        cube = ids[0]
        filmId = ids[1]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cube)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        thread(name = "faces de la salle") { lireFaces(mienne) }
        sansGens {
            gens = Programme(ENTETE + SOMMETS_GENS, ENTETE + "#extension GL_OES_EGL_image_external_essl3 : require\n" + COULEUR_GENS)
            preparerFilm()
        }
    }

    /** Sans la vidéo, les personnes restent immobiles : elles sont aussi dans l'image de la salle. */
    private inline fun sansGens(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w("Salle", "personnes immobiles", e)
            gens = null
        }
    }

    private fun lireFaces(mienne: Int) {
        try {
            val modeste = vue.context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
            val reglage = BitmapFactory.Options().apply { inSampleSize = if (modeste) 2 else 1; inPreferredConfig = Bitmap.Config.RGB_565.takeIf { modeste } ?: Bitmap.Config.ARGB_8888 }
            for ((i, face) in FACES.withIndex()) {
                if (mienne != generation) return
                val image = checkNotNull(vue.context.assets.open("salle/$face.webp").use { BitmapFactory.decodeStream(it, null, reglage) }) { "image $face illisible" }
                facesLues += Face(mienne, i, image)
                vue.requestRender()
            }
        } catch (e: Exception) {
            surPanne(e)
        } catch (e: OutOfMemoryError) {
            surPanne(e)
        }
    }

    /** Une face par dessin, pour ne pas bloquer l'écran. */
    private fun chargerFace() {
        val face = facesLues.poll() ?: return
        if (face.generation == generation) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cube)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + face.place, 0, face.image, 0)
            check(GLES30.glGetError() == GLES30.GL_NO_ERROR) { "image ${FACES[face.place]} refusée" }
            if (++facesPretes == FACES.size) apparition = SystemClock.uptimeMillis()
        }
        face.image.recycle()
        vue.requestRender()
    }

    private fun chargerImageDuFilm() {
        if (!imagePrete) return
        imagePrete = false
        val f = film ?: return
        sansGens {
            f.updateTexImage()
            f.getTransformMatrix(cadrage)
            if (presence == 0L) presence = SystemClock.uptimeMillis()
        }
    }

    private fun preparerFilm() {
        val vignettes = lireVignettes(vue.context)
        val ordre = intArrayOf(0, 2, 1, 1, 2, 3)
        points = tampon(vignettes.flatMap { v -> coins(v).let { c -> ordre.flatMap { k -> List(3) { c[k * 3 + it] } } } }.toFloatArray())
        places = tampon(vignettes.flatMap { v ->
            ordre.flatMap { k -> listOf(v.place[if (k % 2 == 0) 0 else 2], v.place[if (k < 2) 1 else 3], (k % 2).toFloat(), (k / 2).toFloat()) }
        }.toFloatArray())
        sommets = vignettes.size * 6
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, filmId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        film?.release()
        val nouveau = SurfaceTexture(filmId)
        film = nouveau
        imagePrete = false
        nouveau.setOnFrameAvailableListener {
            if (film === nouveau) {
                imagePrete = true
                vue.requestRender()
            }
        }
        val toile = Surface(nouveau)
        principal.post { vue.peindreSur(toile) }
    }

    override fun onSurfaceChanged(gl: GL10?, largeur: Int, hauteur: Int) {
        GLES30.glViewport(0, 0, largeur, hauteur)
        champ = champ(largeur, hauteur)
    }

    override fun onDrawFrame(gl: GL10?) = essayer {
        chargerFace()
        chargerImageDuFilm()
        val c = couleurFond
        GLES30.glClearColor(c.red, c.green, c.blue, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val fond = salle
        if (fond == null || facesPretes < FACES.size) return@essayer
        val maintenant = SystemClock.uptimeMillis()
        val attendue = limite
        if (attendue != 0L) {
            if (maintenant < attendue) return@essayer vue.requestRender()
            montrer()
        }
        val montee = ((maintenant - apparition) / 600f).coerceIn(0f, 1f)
        commun(fond, c, montee)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, cube)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, ecran)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        val devant = gens
        val venue = if (presence == 0L) 0f else ((maintenant - presence) / 600f).coerceIn(0f, 1f)
        if (devant != null && venue > 0) {
            commun(devant, c, montee)
            GLES30.glUniform1f(devant.lieu("presence"), venue)
            GLES30.glUniformMatrix4fv(devant.lieu("cadrage"), 1, false, cadrage, 0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, filmId)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, points)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 0, places)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, sommets)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        if (montee < 1 || venue > 0 && venue < 1) vue.requestRender()
        if (!dessinee) {
            dessinee = true
            lancements.oublier()
        }
    }

    private fun commun(p: Programme, c: Color, montee: Float) {
        GLES30.glUseProgram(p.id)
        // `orientation` est rangée par lignes : OpenGL la transpose.
        GLES30.glUniformMatrix3fv(p.lieu("vue"), 1, true, orientation, 0)
        GLES30.glUniform2f(p.lieu("champ"), champ[0], champ[1])
        GLES30.glUniform3f(p.lieu("couleurFond"), c.red, c.green, c.blue)
        GLES30.glUniform1f(p.lieu("apparition"), montee)
    }

    private inline fun essayer(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            surPanne(e)
        } catch (e: OutOfMemoryError) {
            surPanne(e)
        }
    }
}

class VueSalle(contexte: Context, onPanne: () -> Unit) : GLSurfaceView(contexte) {
    val dessin = Dessin(this, onPanne)
    private val boucle = Boucle(contexte)
    private val mouvement = Mouvement(contexte) {
        dessin.tourner(it)
        requestRender()
    }
    private var marche = false
    private val lancements = Lancements(contexte)

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(dessin)
        renderMode = RENDERMODE_WHEN_DIRTY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    internal fun peindreSur(toile: Surface?) = boucle.peindreSur(toile)

    /** Capteur, vidéo et dessin ne tournent que si la salle se voit. */
    fun marcher(oui: Boolean) {
        if (oui == marche) return
        marche = oui
        if (oui) {
            lancements.commencer()
            dessin.attendreMesure(mouvement.reprendre())
            onResume()
        } else {
            mouvement.arreter()
            onPause()
            // Quitter avant le premier dessin n'est pas une panne.
            lancements.oublier()
        }
        boucle.activer(oui)
    }

    fun fermer() {
        marcher(false)
        boucle.peindreSur(null)
    }
}

/** La salle des séances, vue d'un siège, qui suit les mouvements du téléphone. Rien si le téléphone ne peut pas l'afficher. */
@Composable
fun FondSalle(visible: Boolean, modifier: Modifier = Modifier) {
    val contexte = LocalContext.current
    var panne by remember { mutableStateOf((contexte.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) < 0x30000 || !Lancements(contexte).permis) }
    if (panne) return
    val cycle = LocalLifecycleOwner.current.lifecycle
    var devant by remember { mutableStateOf(cycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val vue = remember { VueSalle(contexte) { panne = true } }
    val couleurFond = MaterialTheme.colorScheme.background
    DisposableEffect(cycle, vue) {
        val suivi = LifecycleEventObserver { _, _ ->
            devant = cycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!devant) vue.marcher(false)
        }
        cycle.addObserver(suivi)
        onDispose {
            cycle.removeObserver(suivi)
            vue.fermer()
        }
    }
    AndroidView({ vue }, modifier) {
        it.dessin.couleurFond = couleurFond
        it.visibility = if (visible) View.VISIBLE else View.GONE
        it.marcher(visible && devant)
        it.requestRender()
    }
}
