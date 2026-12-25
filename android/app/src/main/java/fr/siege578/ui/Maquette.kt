package fr.siege578.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Angles en degrés : `inclinaison` 90 pour la vue de dessus, 0 à l'horizontale. `zoom` agrandit autour du milieu du cadre,
 * puis (`dx`, `dy`) décale l'image, en pixels.
 */
data class Vue(val lacet: Float, val inclinaison: Float, val zoom: Float = 1f, val dx: Float = 0f, val dy: Float = 0f) {
    /** `trajet` du doigt en dp : vers le haut, on descend vers les gradins ; de côté, on tourne autour. */
    fun glisser(trajet: Offset) =
        copy(lacet = lacet - trajet.x * 0.3f, inclinaison = (inclinaison + trajet.y * 0.3f).coerceIn(15f, 90f))

    /** Deux doigts : le point de la salle sous `foyer` reste sous les doigts. */
    fun pincer(facteur: Float, foyer: Offset, trajet: Offset, largeur: Float, hauteur: Float): Vue {
        val nouveau = (zoom * facteur).coerceIn(1f, 4f)
        if (nouveau == 1f) return Vue(lacet, inclinaison)
        val part = nouveau / zoom
        val (fx, fy) = foyer.x - largeur / 2 to foyer.y - hauteur / 2
        val (mx, my) = largeur / 2 * (nouveau - 1) to hauteur / 2 * (nouveau - 1)
        return Vue(
            lacet, inclinaison, nouveau,
            (fx - (fx - dx) * part + trajet.x).coerceIn(-mx, mx), (fy - (fy - dy) * part + trajet.y).coerceIn(-my, my),
        )
    }

    /** Presque à plat et presque de face : on termine le geste. */
    fun relacher(): Vue {
        val tour = lacet.mod(360f)
        return if (zoom == 1f && inclinaison > 80f && min(tour, 360f - abs(tour)) < 12f) DESSUS else this
    }

    companion object {
        val DESSUS = Vue(0f, 90f)

        /** À l'ouverture : de trois quarts, pour voir d'emblée le relief de la salle. */
        val TROIS_QUARTS = Vue(30f, 32f)
    }
}

/** Point autour duquel la maquette tourne. */
private const val PIVOT_Y = 270f
private const val PIVOT_H = 50f
private const val RECUL = 1500f

/** Un mur vu presque par la tranche ne montre qu'un liseré : on ne le dessine pas. */
private const val TRANCHE = RECUL * 0.05f

/**
 * L'hémicycle en volume, un fauteuil par siège. Tout est calculé une fois, puis projeté à chaque image dans des
 * tableaux réutilisés, prêts pour `Canvas.drawVertices`.
 */
class Maquette(places: Map<Int, Offset>) {
    private val numeros = places.keys.toIntArray()
    private val rangs = numeros.withIndex().associate { (i, n) -> n to i }
    private val monde: FloatArray
    private val mobiles: BooleanArray
    private val quads: IntArray
    private val fixes: IntArray
    private val lumieres: FloatArray
    private val zones: FloatArray
    private val couches: IntArray
    private val siegeDe: IntArray
    private val panDe: IntArray
    private val pans: List<Pan>

    init {
        val volume = Volume()
        volume.salle(places.values)
        for ((rang, numero) in numeros.withIndex()) volume.fauteuil(places.getValue(numero), rang)
        monde = volume.sommets.toFloatArray()
        mobiles = volume.mobiles.toBooleanArray()
        quads = volume.coins.toIntArray()
        fixes = volume.couleurs.toIntArray()
        lumieres = volume.lumieres.toFloatArray()
        zones = volume.images.toFloatArray()
        couches = IntArray(volume.couches.size) { volume.couches[it].ordinal }
        siegeDe = volume.sieges.toIntArray()
        pans = volume.pans.filterNotNull().distinct()
        val rangDuPan = pans.withIndex().associate { (i, pan) -> pan to i }
        panDe = IntArray(volume.pans.size) { i -> volume.pans[i]?.let(rangDuPan::getValue) ?: -1 }
    }

    private val x = FloatArray(mobiles.size)
    private val y = FloatArray(mobiles.size)
    private val proche = FloatArray(mobiles.size)
    private val ordre = LongArray(siegeDe.size)
    private val centres = FloatArray(numeros.size * 2)
    private val panVisible = BooleanArray(pans.size)
    private val couleurs = IntArray(numeros.size)

    /** Triangles à dessiner, du plus loin au plus proche : `nombre` valeurs de `points` et d'`images`, une teinte pour deux. */
    val points = FloatArray(siegeDe.size * 12)
    val images = FloatArray(siegeDe.size * 12)
    val teintes = IntArray(siegeDe.size * 6)
    var nombre = 0
        private set

    /** `couleur` reçoit un numéro de siège. */
    fun projeter(vue: Vue, largeur: Float, hauteur: Float, couleur: (Int) -> Int) {
        // Vus de dessus, les murs disparaissent ; ils se lèvent dès qu'on incline.
        val levee = ((90f - vue.inclinaison) / 25f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        placer(vue, largeur, hauteur, levee)
        var visibles = 0
        for (q in siegeDe.indices) {
            if (panDe[q] >= 0 && (levee == 0f || !panVisible[panDe[q]])) continue
            val a = quads[4 * q]
            val b = quads[4 * q + 1]
            val c = quads[4 * q + 2]
            val d = quads[4 * q + 3]
            // Une face vue de dos tourne dans l'autre sens.
            if ((x[c] - x[a]) * (y[d] - y[b]) - (y[c] - y[a]) * (x[d] - x[b]) >= 0f) continue
            val profondeur = (proche[a] + proche[b] + proche[c] + proche[d]) / 4 + 5000f
            ordre[visibles++] = (((couches[q] * 10_000f + profondeur) * 100).toLong() shl 32) or q.toLong()
        }
        ordre.sort(0, visibles)
        nombre = 0
        for (i in numeros.indices) couleurs[i] = couleur(numeros[i])
        for (i in 0 until visibles) {
            val q = ordre[i].toInt()
            val siege = siegeDe[q]
            for (coin in TRIANGLES) {
                val k = 4 * q + coin
                val sommet = quads[k]
                teintes[nombre / 2] = if (siege < 0) fixes[k] else eclairer(couleurs[siege], lumieres[k])
                images[nombre] = zones[2 * k]
                points[nombre++] = x[sommet]
                images[nombre] = zones[2 * k + 1]
                points[nombre++] = y[sommet]
            }
        }
    }

    /** Tourne, incline, met en perspective, cadre le tout au plus large, puis agrandit. */
    private fun placer(vue: Vue, largeur: Float, hauteur: Float, levee: Float) {
        val lacet = vue.lacet * PI.toFloat() / 180
        val inclinaison = vue.inclinaison * PI.toFloat() / 180
        val (cl, sl) = cos(lacet) to sin(lacet)
        val (ci, si) = cos(inclinaison) to sin(inclinaison)
        val (oeilX, oeilY) = CENTRE_X + RECUL * sl * ci to PIVOT_Y + RECUL * cl * ci
        for ((i, pan) in pans.withIndex()) panVisible[i] = (oeilX - pan.x) * pan.nx + (oeilY - pan.y) * pan.ny > TRANCHE
        var gauche = Float.MAX_VALUE
        var droite = -Float.MAX_VALUE
        var haut = Float.MAX_VALUE
        var bas = -Float.MAX_VALUE
        for (i in x.indices) {
            val px = monde[3 * i] - CENTRE_X
            val py = monde[3 * i + 1] - PIVOT_Y
            val h = (if (mobiles[i]) monde[3 * i + 2] * levee else monde[3 * i + 2]) - PIVOT_H
            val devant = px * sl + py * cl
            val vers = devant * ci + h * si
            val k = RECUL / (RECUL - vers)
            x[i] = (px * cl - py * sl) * k
            y[i] = (devant * si - h * ci) * k
            proche[i] = vers
            gauche = min(gauche, x[i]); droite = max(droite, x[i])
            haut = min(haut, y[i]); bas = max(bas, y[i])
        }
        val echelle = min(largeur / (droite - gauche), hauteur / (bas - haut)) * vue.zoom
        val dx = largeur / 2 - (gauche + droite) / 2 * echelle + vue.dx
        val dy = hauteur / 2 - (haut + bas) / 2 * echelle + vue.dy
        for (i in x.indices) {
            x[i] = x[i] * echelle + dx
            y[i] = y[i] * echelle + dy
        }
        // Les fauteuils viennent en dernier, 16 sommets chacun : le milieu d'un siège est la moyenne des 8 de l'assise.
        val premier = x.size - numeros.size * 16
        for (rang in numeros.indices) {
            var sx = 0f
            var sy = 0f
            for (i in 0 until 8) {
                sx += x[premier + rang * 16 + i]
                sy += y[premier + rang * 16 + i]
            }
            centres[2 * rang] = sx / 8
            centres[2 * rang + 1] = sy / 8
        }
    }

    val sieges: Set<Int> get() = rangs.keys

    fun connait(numero: Int) = numero in rangs

    /** Milieu d'un siège à l'écran, après `projeter`. */
    fun ecran(numero: Int): Offset = rangs.getValue(numero).let { Offset(centres[2 * it], centres[2 * it + 1]) }

    fun siegeProche(point: Offset, distance: Float, parmi: Set<Int>): Int? =
        parmi.minByOrNull { (ecran(it) - point).getDistance() }?.takeIf { (ecran(it) - point).getDistance() <= distance }

    private companion object {
        val TRIANGLES = intArrayOf(0, 1, 2, 0, 2, 3)
    }
}
