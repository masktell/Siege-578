package fr.siege578.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Place de chaque image dans `decor.webp`, fabriqué par `outils/decor.sh` à partir de photos de la salle. */
enum class Zone(val x: Int, val y: Int, val l: Int, val h: Int, val mur: Boolean = true) {
    UNI(206, 630, 4, 4, mur = false),
    FRONTON(0, 0, 512, 140),
    NICHES(0, 144, 512, 200),
    BAS_RELIEF(0, 348, 512, 96),
    GALERIE(516, 0, 180, 360),
    HORLOGE(700, 0, 180, 360),
    TENTURE(884, 0, 140, 184),
    PORTE(884, 188, 138, 90),
    BALCON(0, 448, 320, 80),
    CORNICHE(324, 448, 256, 176),
    CORNICHE_FOND(584, 448, 256, 64),
    FRESQUES(0, 532, 320, 80),
    TRIBUNE(584, 516, 320, 168, mur = false),
    BUREAU(0, 616, 160, 54, mur = false),
}

// Sur le plan officiel, les sièges forment 12 rangées en arc autour de ce point, tous les 24,6.
const val CENTRE_X = 422f
const val CENTRE_Y = 420f
private const val RANGEE_1 = 125f
private const val ECART = 24.6f
private const val RANGEES = 12
private const val PENTE = 0.42f
private const val DEBORD = 0.13f

// Hauteurs des murs, dans les proportions des photos.
private const val SOMMET_GRADINS = 113f
private const val BAS_BALCON = 135f
private const val HAUT_BALCON = 155f
private const val HAUT_COLONNES = 295f
private const val HAUT_CORNICHE = 344f
private const val HAUT_FRESQUES = 376f

/** Vingt colonnes en arc ; les quatre autres de la salle encadrent la tapisserie et les statues. */
private const val COLONNES = 20
private const val RAYON_SALLE = 411f
private const val RAYON_GALERIE = 434f
private const val MUR_Y = 512f
private const val BORD_MUR = 364f

private fun rvb(couleur: Int) = 0xFF000000.toInt() or couleur
val OR = rvb(0xD9A441)
val MARBRE = rvb(0xF3EDE2)
private val BLANC = rvb(0xFFFFFF)
private val BOIS_CLAIR = rvb(0xA8713A)
private val BOIS = rvb(0x6A3A1E)
private val ACAJOU = rvb(0x4A221A)
private val TAPIS = rvb(0x56101F)
private val VELOURS_VIF = rvb(0xA3162F)
private val MARBRE_ROUGE = rvb(0x6B4440)
private val MARBRE_BLOND = rvb(0xA08A6C)
private val TERRE = rvb(0x2A1A18)
private val SOCLE = rvb(0x1C1719)
private val DALLE_CLAIRE = rvb(0x8F8B82)
private val DALLE_SOMBRE = rvb(0x4C5753)

private fun hauteur(rayon: Float) = (rayon - RANGEE_1) * PENTE

private fun surArc(rayon: Float, angle: Float) = Offset(CENTRE_X + rayon * cos(angle), CENTRE_Y + rayon * sin(angle))

private fun Volume.sommet(place: Offset, h: Float) = sommet(place.x, place.y, h)

/** La salle, sans ses fauteuils. */
fun Volume.salle(places: Collection<Offset>) {
    sol()
    gradins()
    pupitres(places)
    colonnade()
    murDeLaTribune()
    tribune()
}

private fun Volume.sol() {
    // Jusqu'au pied du mur de la tribune, pans coupés compris.
    val coin = surArc(RAYON_SALLE, DEBORD)
    for ((x1, y1, x2, y2) in listOf(listOf(coin.x, 410f, coin.x, coin.y), listOf(coin.x, coin.y, CENTRE_X + BORD_MUR, MUR_Y))) face(
        intArrayOf(sommet(2 * CENTRE_X - x1, y1, 0f), sommet(x1, y1, 0f), sommet(x2, y2, 0f), sommet(2 * CENTRE_X - x2, y2, 0f)),
        0f, 0f, 1f, TERRE, Couche.TERRE,
    )
    fun dalle(rayon: Float, angle: Float) = surArc(rayon, angle).let { sommet(it.x, minOf(it.y, MUR_Y), 0f) }
    val rayons = floatArrayOf(6f, 34f, 40f, 74f, 80f, 109f)
    for (anneau in 0 until rayons.size - 1) for (part in 0 until 32) {
        val (a1, a2) = 2 * PI.toFloat() * part / 32 to 2 * PI.toFloat() * (part + 1) / 32
        val (r1, r2) = rayons[anneau] to rayons[anneau + 1]
        val couleur = if (anneau % 2 == 1) ACAJOU else if ((part / 2 + anneau / 2) % 2 == 0) DALLE_CLAIRE else DALLE_SOMBRE
        face(
            intArrayOf(dalle(r1, a1), dalle(r2, a1), dalle(r2, a2), dalle(r1, a2)),
            0f, 0f, 1f, couleur, Couche.DALLES,
        )
    }
}

private fun Volume.gradins() {
    val segments = 40
    fun angle(part: Int) = -PI.toFloat() - DEBORD + (PI.toFloat() + 2 * DEBORD) * part / segments
    for (rangee in 0 until RANGEES) {
        val rayon = RANGEE_1 + rangee * ECART
        val h = hauteur(rayon)
        val (dedans, dehors) = rayon - 16f to if (rangee == RANGEES - 1) RAYON_SALLE else rayon - 16f + ECART
        for (part in 0 until segments) {
            val (a, b) = angle(part) to angle(part + 1)
            face(
                intArrayOf(sommet(surArc(dedans, a), h), sommet(surArc(dedans, b), h), sommet(surArc(dehors, b), h), sommet(surArc(dehors, a), h)),
                0f, 0f, 1f, TAPIS, Couche.GRADINS, floatArrayOf(1.1f, 1.1f, 0.7f, 0.7f),
            )
            val milieu = (a + b) / 2
            if (rangee > 0) face(
                intArrayOf(
                    sommet(surArc(dedans, a), h - ECART * PENTE), sommet(surArc(dedans, b), h - ECART * PENTE),
                    sommet(surArc(dedans, b), h), sommet(surArc(dedans, a), h),
                ),
                -cos(milieu), -sin(milieu), 0f, ACAJOU, Couche.GRADINS,
            )
            // Le dos de la salle, quand on passe derrière.
            if (rangee == RANGEES - 1) face(
                intArrayOf(sommet(surArc(dehors, a), 0f), sommet(surArc(dehors, b), 0f), sommet(surArc(dehors, b), h), sommet(surArc(dehors, a), h)),
                cos(milieu), sin(milieu), 0f, SOCLE, Couche.DEVANT, floatArrayOf(0.25f, 0.25f, 1f, 1f),
            )
        }
        for ((bout, sens) in listOf(angle(0) to -1f, angle(segments) to 1f)) face(
            intArrayOf(sommet(surArc(dedans, bout), 0f), sommet(surArc(dehors, bout), 0f), sommet(surArc(dehors, bout), h), sommet(surArc(dedans, bout), h)),
            -sin(bout) * sens, cos(bout) * sens, 0f, ACAJOU, Couche.GRADINS, floatArrayOf(0.6f, 0.6f, 1.3f, 1.3f),
        )
    }
}

/** Un pupitre en bois court devant chaque suite de sièges voisins. */
private fun Volume.pupitres(places: Collection<Offset>) {
    val rangees = places.map { hypot(it.x - CENTRE_X, it.y - CENTRE_Y) to atan2(it.y - CENTRE_Y, it.x - CENTRE_X) }
        // `atan2` saute de -π à π à gauche du plan : on remet ces sièges à la suite.
        .map { (r, a) -> r to if (a > PI / 2) a - 2 * PI.toFloat() else a }
        .groupBy { (r, _) -> ((r - RANGEE_1) / ECART).roundToInt() }
    for (rangee in rangees.values) {
        val r = rangee.map { it.first }.average().toFloat()
        val angles = rangee.map { it.second }.sorted()
        val h = hauteur(r)
        fun voisins(a: Float, b: Float) = (b - a) * r < 17f
        for ((i, a) in angles.withIndex()) {
            val seulAvant = i == 0 || !voisins(angles[i - 1], a)
            val seulApres = i == angles.lastIndex || !voisins(a, angles[i + 1])
            val a1 = if (seulAvant) a - 6.3f / r else (angles[i - 1] + a) / 2
            val a2 = if (seulApres) a + 6.3f / r else (angles[i + 1] + a) / 2
            fun coin(rayon: Float, angle: Float, haut: Float) = sommet(surArc(rayon, angle), h + haut)
            val (dedans, dehors) = r - 15f to r - 9f
            face(intArrayOf(coin(dedans, a1, 7f), coin(dedans, a2, 7f), coin(dehors, a2, 7f), coin(dehors, a1, 7f)), 0f, 0f, 1f, BOIS_CLAIR, Couche.OBJET, floatArrayOf(1.15f, 1.15f, 0.85f, 0.85f))
            face(intArrayOf(coin(dedans, a1, 0f), coin(dedans, a2, 0f), coin(dedans, a2, 7f), coin(dedans, a1, 7f)), -cos(a), -sin(a), 0f, BOIS, Couche.OBJET, floatArrayOf(0.6f, 0.6f, 1f, 1f))
            for ((bout, sens, seul) in listOf(Triple(a1, -1f, seulAvant), Triple(a2, 1f, seulApres))) if (seul) face(
                intArrayOf(coin(dedans, bout, 0f), coin(dehors, bout, 0f), coin(dehors, bout, 7f), coin(dedans, bout, 7f)),
                -sin(bout) * sens, cos(bout) * sens, 0f, BOIS, Couche.OBJET,
            )
        }
    }
}

/** Assise et dossier de velours. Les huit premiers sommets de chaque fauteuil sont ceux de l'assise. */
fun Volume.fauteuil(place: Offset, rang: Int) {
    val angle = atan2(place.y - CENTRE_Y, place.x - CENTRE_X)
    val h = hauteur(hypot(place.x - CENTRE_X, place.y - CENTRE_Y))
    bloc(place.x, place.y, angle, 11f, -6f, 3f, h, h + 5f, BLANC, siege = rang, dos = false)
    bloc(place.x, place.y, angle, 11.4f, 3f, 6.5f, h, h + 14f, BLANC, siege = rang)
}

/** Le mur en arc : marbre, balcon, galeries du public derrière les colonnes, corniche et bas de la coupole. */
private fun Volume.colonnade() {
    val travees = COLONNES - 1
    val tranches = 3
    fun angle(part: Float) = -PI.toFloat() - DEBORD + (PI.toFloat() + 2 * DEBORD) * part / travees
    for (travee in 0 until travees) for (tranche in 0 until tranches) {
        val (t1, t2) = tranche.toFloat() / tranches to (tranche + 1f) / tranches
        val (a, b) = angle(travee + t1) to angle(travee + t2)
        fun arc(
            rayon: Float, bas: Float, haut: Float, couleur: Int, zone: Zone = Zone.UNI, couche: Couche = Couche.MUR,
            lumiereBas: Float = 1f, lumiereHaut: Float = 1f, rayonHaut: Float = rayon,
        ) {
            val (p, q) = surArc(rayon, a) to surArc(rayon, b)
            val (ph, qh) = surArc(rayonHaut, a) to surArc(rayonHaut, b)
            mur(p.x, p.y, q.x, q.y, bas, haut, couleur, zone, t1..t2, 1, couche, lumiereBas, lumiereHaut, ph.x, ph.y, qh.x, qh.y)
        }
        arc(RAYON_SALLE + 2f, SOMMET_GRADINS - 6f, BAS_BALCON, MARBRE_BLOND, lumiereBas = 0.9f, lumiereHaut = 0.45f)
        arc(RAYON_GALERIE, HAUT_BALCON, HAUT_COLONNES, BLANC, if (travee == travees / 2) Zone.HORLOGE else Zone.GALERIE)
        arc(RAYON_SALLE, BAS_BALCON, HAUT_BALCON, BLANC, Zone.BALCON, Couche.RELIEF, 0.8f, 1f)
        arc(RAYON_SALLE, HAUT_COLONNES, HAUT_CORNICHE, BLANC, Zone.CORNICHE, Couche.RELIEF)
        arc(RAYON_SALLE + 2f, HAUT_CORNICHE, HAUT_FRESQUES, BLANC, Zone.FRESQUES, Couche.RELIEF, 1f, 0.75f, rayonHaut = RAYON_SALLE - 8f)
        val milieu = (a + b) / 2
        val coins = listOf(RAYON_SALLE to a, RAYON_SALLE to b, RAYON_GALERIE to b, RAYON_GALERIE to a)
            .map { (r, angle) -> surArc(r, angle).let { sommet(it.x, it.y, HAUT_BALCON, mobile = true) } }.toIntArray()
        val devant = surArc(RAYON_SALLE, milieu)
        face(coins, 0f, 0f, 1f, TAPIS, Couche.MUR, pan = Pan(devant.x, devant.y, -cos(milieu), -sin(milieu)))
    }
    for (i in 0 until COLONNES) {
        val a = angle(i.toFloat())
        val p = surArc(RAYON_SALLE + 9f, a)
        colonne(p.x, p.y, HAUT_BALCON, HAUT_COLONNES, 7.5f, Pan(p.x, p.y, -cos(a), -sin(a)))
    }
}

/** Le mur droit : statues, tapisserie et bas-relief au centre, tentures de chaque côté. De gauche à droite, vu des députés. */
private fun Volume.murDeLaTribune() {
    val y = MUR_Y
    val centre = 180f
    val bord = BORD_MUR
    fun pan(x1: Float, y1: Float, x2: Float, y2: Float, avecPorte: Boolean) {
        mur(x1, y1, x2, y2, 0f, 88f, MARBRE_ROUGE, lumiereBas = 0.45f, lumiereHaut = 0.9f)
        mur(x1, y1, x2, y2, 88f, HAUT_BALCON, if (avecPorte) BLANC else MARBRE_ROUGE, if (avecPorte) Zone.PORTE else Zone.UNI, tranches = 2)
        mur(x1, y1, x2, y2, HAUT_BALCON, HAUT_COLONNES, BLANC, Zone.TENTURE, tranches = 2)
        mur(x1, y1, x2, y2, HAUT_COLONNES, HAUT_CORNICHE, BLANC, Zone.CORNICHE_FOND, tranches = 2)
        mur(x1, y1, x2, y2, HAUT_CORNICHE, HAUT_FRESQUES, MARBRE_ROUGE, lumiereHaut = 0.6f)
    }
    val coin = surArc(RAYON_SALLE + 2f, DEBORD)
    val milieu = (centre + bord) / 2
    pan(coin.x, coin.y, CENTRE_X + bord, y, false)
    pan(CENTRE_X + bord, y, CENTRE_X + milieu, y, true)
    pan(CENTRE_X + milieu, y, CENTRE_X + centre, y, false)
    pan(CENTRE_X - centre, y, CENTRE_X - milieu, y, false)
    pan(CENTRE_X - milieu, y, CENTRE_X - bord, y, true)
    pan(CENTRE_X - bord, y, 2 * CENTRE_X - coin.x, coin.y, false)
    val (gauche, droite) = CENTRE_X + centre to CENTRE_X - centre
    mur(gauche, y, droite, y, 0f, 90f, ACAJOU, tranches = 4, lumiereBas = 0.6f, lumiereHaut = 1.2f)
    mur(gauche, y, droite, y, 90f, HAUT_BALCON, BLANC, Zone.BAS_RELIEF, tranches = 8)
    mur(gauche, y, droite, y, HAUT_BALCON, HAUT_COLONNES, BLANC, Zone.NICHES, tranches = 8)
    mur(gauche, y, droite, y, HAUT_COLONNES, 393f, BLANC, Zone.FRONTON, tranches = 8)
    // Aux mêmes endroits que sur la photo.
    for (part in listOf(0.027f, 0.242f, 0.748f, 0.951f)) {
        val x = gauche - part * 2 * centre
        colonne(x, y - 6f, HAUT_BALCON, HAUT_COLONNES, 7.5f, Pan(x, y, 0f, -1f))
    }
}

private fun Volume.tribune() {
    val angle = PI.toFloat() / 2
    fun meuble(
        x: Float, y: Float, largeur: Float, profondeur: Float, bas: Float, haut: Float, couleur: Int,
        dessus: Int = couleur, zone: Zone = Zone.UNI,
    ) = bloc(CENTRE_X + x, y, angle, largeur, -profondeur / 2, profondeur / 2, bas, haut, couleur, dessus = dessus, devant = if (zone == Zone.UNI) couleur else BLANC, zone = zone)
    // Table des comptes rendus, puis tribune de l'orateur et bancs des secrétaires.
    meuble(0f, 420f, 40f, 7f, 0f, 9f, BOIS, BOIS_CLAIR)
    meuble(0f, 438f, 52f, 10f, 0f, 27f, MARBRE_BLOND, MARBRE)
    // L'estrade, le bureau du président et son fauteuil.
    meuble(0f, 466f, 130f, 34f, 0f, 24f, ACAJOU, TAPIS)
    bloc(CENTRE_X, 438f, angle, 52f, -5.2f, -5f, 0f, 27f, MARBRE, devant = BLANC, zone = Zone.TRIBUNE, dos = false)
    meuble(0f, 464f, 44f, 8f, 24f, 39f, BOIS, BOIS_CLAIR, Zone.BUREAU)
    meuble(0f, 474f, 12f, 8f, 24f, 32f, VELOURS_VIF)
    meuble(0f, 479f, 13f, 3f, 24f, 50f, VELOURS_VIF, OR)
    for (cote in listOf(-1f, 1f)) {
        meuble(cote * 58f, 442f, 60f, 8f, 0f, 20f, ACAJOU, BOIS_CLAIR)
        for (marche in 0 until 3) meuble(cote * (69f + marche * 8f), 466f, 8f, 26f, 0f, 18f - marche * 6f, MARBRE_BLOND, VELOURS_VIF)
        val mat = CENTRE_X + cote * 30f
        bloc(mat, 482f, angle, 1f, -0.5f, 0.5f, 24f, 72f, OR)
        val bandes = if (cote > 0) intArrayOf(rvb(0x1F3FA0), BLANC, rvb(0xD8232F)) else IntArray(3) { rvb(0x1F3FA0) }
        for ((i, bande) in bandes.withIndex()) for (sens in listOf(-1f, 1f)) {
            val (x1, x2) = mat - i * 4.5f to mat - (i + 1) * 4.5f
            face(
                intArrayOf(sommet(x1, 482f, 48f), sommet(x2, 482f, 46f), sommet(x2, 482f, 68f), sommet(x1, 482f, 70f)),
                0f, sens, 0f, bande, Couche.OBJET, floatArrayOf(0.7f, 0.85f, 1f, 0.9f),
            )
        }
    }
}
