package fr.siege578.ui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Du premier dessiné au dernier : chaque couche peut recouvrir les précédentes. */
enum class Couche { TERRE, DALLES, MUR, RELIEF, GRADINS, OBJET, DEVANT }

/** Pan de mur, avec sa direction vers la salle : on ne le dessine que vu de ce côté-là. */
class Pan(val x: Float, val y: Float, val nx: Float, val ny: Float)

fun eclairer(couleur: Int, part: Float): Int {
    fun canal(decalage: Int) = min(255, (((couleur shr decalage) and 0xFF) * part).toInt()) shl decalage
    return 0xFF000000.toInt() or canal(16) or canal(8) or canal(0)
}

/** Assemble des faces à quatre coins. Repère : `x` et `y` du plan officiel, `h` la hauteur. */
class Volume {
    val sommets = ArrayList<Float>()

    /** Sommets d'un mur : ils se lèvent quand on quitte la vue de dessus. */
    val mobiles = ArrayList<Boolean>()
    val coins = ArrayList<Int>()
    val couleurs = ArrayList<Int>()
    val lumieres = ArrayList<Float>()
    val images = ArrayList<Float>()
    val couches = ArrayList<Couche>()
    val pans = ArrayList<Pan?>()

    /** Rang du siège auquel la face appartient, ou -1. */
    val sieges = ArrayList<Int>()

    fun sommet(x: Float, y: Float, h: Float, mobile: Boolean = false): Int {
        sommets += x; sommets += y; sommets += h
        mobiles += mobile
        return mobiles.size - 1
    }

    /**
     * Face dont l'endroit regarde vers (`nx`, `ny`, `nh`). `lumiere` et `image` (parts de la zone, de gauche à droite
     * et de haut en bas) suivent l'ordre des coins.
     */
    fun face(
        quatre: IntArray, nx: Float, ny: Float, nh: Float, couleur: Int, couche: Couche,
        lumiere: FloatArray = PLEINE, zone: Zone = Zone.UNI, image: FloatArray = ENTIERE, pan: Pan? = null, siege: Int = -1,
    ) {
        fun ecart(a: Int, b: Int, axe: Int) = sommets[3 * quatre[b] + axe] - sommets[3 * quatre[a] + axe]
        val (ax, ay, ah) = List(3) { ecart(0, 2, it) }
        val (bx, by, bh) = List(3) { ecart(1, 3, it) }
        val sens = (ay * bh - ah * by) * nx + (ah * bx - ax * bh) * ny + (ax * by - ay * bx) * nh
        for (i in if (sens > 0) ENVERS else ENDROIT) {
            coins += quatre[i]
            couleurs += eclairer(couleur, lumiere[i])
            lumieres += lumiere[i]
            // Un demi-pixel de marge : le lissage ne doit pas déborder sur l'image voisine.
            images += zone.x + 0.5f + image[2 * i] * (zone.l - 1f)
            images += zone.y + 0.5f + image[2 * i + 1] * (zone.h - 1f)
        }
        couches += couche
        pans += pan
        sieges += siege
    }

    /**
     * Bloc posé en (`px`, `py`), l'avant tourné à l'opposé de `angle` : `avant` et `arriere` se comptent dans cette direction.
     * `dessus` et `devant` remplacent la couleur de ces deux faces.
     */
    fun bloc(
        px: Float, py: Float, angle: Float, largeur: Float, avant: Float, arriere: Float, bas: Float, haut: Float,
        couleur: Int, couche: Couche = Couche.OBJET, dessus: Int = couleur, devant: Int = couleur, zone: Zone = Zone.UNI,
        siege: Int = -1, dos: Boolean = true,
    ) {
        val rx = cos(angle)
        val ry = sin(angle)
        val s = IntArray(8) { i ->
            val u = if (i and 1 == 0) -largeur / 2 else largeur / 2
            val v = if (i and 2 == 0) avant else arriere
            sommet(px - ry * u + rx * v, py + rx * u + ry * v, if (i and 4 == 0) bas else haut)
        }
        face(intArrayOf(s[4], s[5], s[7], s[6]), 0f, 0f, 1f, dessus, couche, siege = siege)
        // Coins : bas gauche, bas droite, haut droite, haut gauche.
        fun cote(a: Int, b: Int, nx: Float, ny: Float, teinte: Int, zoneCote: Zone = Zone.UNI) {
            val e = if (zoneCote == Zone.UNI) eclat(nx, ny) else 1f
            val ombre = floatArrayOf(e * 0.72f, e * 0.72f, e, e)
            face(intArrayOf(s[a], s[b], s[b + 4], s[a + 4]), nx, ny, 0f, teinte, couche, ombre, zoneCote, siege = siege)
        }
        cote(0, 1, -rx, -ry, devant, zone)
        cote(1, 3, -ry, rx, couleur)
        cote(2, 0, ry, -rx, couleur)
        if (dos) cote(3, 2, rx, ry, couleur)
    }

    /** Colonne ronde, avec sa base et son chapiteau dorés, adossée à un `pan`. */
    fun colonne(px: Float, py: Float, bas: Float, haut: Float, rayon: Float, pan: Pan) {
        fun anneau(r: Float, h: Float) = IntArray(COTES) {
            val a = 2 * PI.toFloat() * it / COTES
            sommet(px + r * cos(a), py + r * sin(a), h, mobile = true)
        }
        // La lumière vient de la salle, un peu de côté.
        val (lx, ly) = pan.nx * 0.8f - pan.ny * 0.6f to pan.ny * 0.8f + pan.nx * 0.6f
        fun troncon(dessous: IntArray, dessus: IntArray, couleur: Int) {
            for (i in 0 until COTES) {
                val j = (i + 1) % COTES
                fun clarte(k: Int) = (2 * PI.toFloat() * k / COTES).let { 0.55f + 0.5f * max(0f, cos(it) * lx + sin(it) * ly) }
                val milieu = 2 * PI.toFloat() * (i + 0.5f) / COTES
                face(
                    intArrayOf(dessous[i], dessous[j], dessus[j], dessus[i]), cos(milieu), sin(milieu), 0f, couleur, Couche.RELIEF,
                    floatArrayOf(clarte(i), clarte(j), clarte(j), clarte(i)), pan = pan,
                )
            }
        }
        val pied = anneau(rayon * 1.12f, bas + 5f)
        val tete = anneau(rayon * 0.88f, haut - 8f)
        troncon(anneau(rayon * 1.4f, bas), pied, OR)
        troncon(pied, tete, MARBRE)
        troncon(tete, anneau(rayon * 1.6f, haut), OR)
    }

    /**
     * Mur de `gauche` à `droite`, vu de la salle, posé sur le plan ; `parts` découpe l'image en largeur.
     * Le haut peut avancer ou reculer (`xh`, `yh`), pour une voûte.
     */
    fun mur(
        x1: Float, y1: Float, x2: Float, y2: Float, bas: Float, haut: Float, couleur: Int, zone: Zone = Zone.UNI,
        parts: ClosedFloatingPointRange<Float> = 0f..1f, tranches: Int = 1, couche: Couche = Couche.MUR,
        lumiereBas: Float = 1f, lumiereHaut: Float = 1f, xh1: Float = x1, yh1: Float = y1, xh2: Float = x2, yh2: Float = y2,
    ) {
        val longueur = kotlin.math.hypot(x2 - x1, y2 - y1)
        val pan = Pan((x1 + x2) / 2, (y1 + y2) / 2, -(y2 - y1) / longueur, (x2 - x1) / longueur)
        fun entre(a: Float, b: Float, t: Float) = a + (b - a) * t
        for (i in 0 until tranches) for (j in 0 until 2) {
            fun coin(t: Float, v: Float) = sommet(
                entre(entre(x1, xh1, v), entre(x2, xh2, v), t), entre(entre(y1, yh1, v), entre(y2, yh2, v), t), entre(bas, haut, v), true,
            )
            val (t1, t2) = i.toFloat() / tranches to (i + 1f) / tranches
            val (v1, v2) = j / 2f to (j + 1) / 2f
            val (u1, u2) = entre(parts.start, parts.endInclusive, t1) to entre(parts.start, parts.endInclusive, t2)
            val (l1, l2) = entre(lumiereBas, lumiereHaut, v1) to entre(lumiereBas, lumiereHaut, v2)
            face(
                intArrayOf(coin(t1, v1), coin(t2, v1), coin(t2, v2), coin(t1, v2)), pan.nx, pan.ny, 0f, couleur, couche,
                floatArrayOf(l1, l1, l2, l2), zone, floatArrayOf(u1, 1 - v1, u2, 1 - v1, u2, 1 - v2, u1, 1 - v2), pan,
            )
        }
    }

    private companion object {
        const val COTES = 10
        val ENDROIT = intArrayOf(0, 1, 2, 3)
        val ENVERS = intArrayOf(0, 3, 2, 1)
        val PLEINE = floatArrayOf(1f, 1f, 1f, 1f)
        val ENTIERE = floatArrayOf(0f, 1f, 1f, 1f, 1f, 0f, 0f, 0f)

        fun eclat(nx: Float, ny: Float) = 0.62f + 0.25f * max(0f, ny * 0.9f - nx * 0.4f)
    }
}
