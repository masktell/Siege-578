package fr.siege578.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas.VertexMode
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import fr.siege578.domaine.Depute
import fr.siege578.donnees.Choix
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.VoteDepute

/** Taille du plan officiel des sièges (assemblee-nationale.fr, « Situez votre député dans l'hémicycle »). */
const val LARGEUR_PLAN = 845f
const val HAUTEUR_PLAN = 477f

/** Numéro de siège, le même que dans les données de vote, et sa place sur le plan. */
fun lireSieges(contexte: Context): Map<Int, Offset> =
    FORMAT.decodeFromString<Map<String, List<Float>>>(contexte.assets.open("sieges.json").use { it.readBytes().decodeToString() })
        .entries.associate { (numero, place) -> numero.toInt() to Offset(place[0], place[1]) }

/** Le volume et le décor de la salle, longs à préparer : à garder tant que la page est ouverte. */
class Salle(contexte: Context) {
    val maquette = Maquette(lireSieges(contexte))
    val pinceau = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        val planche = contexte.assets.open("decor.webp").use(BitmapFactory::decodeStream)
        shader = BitmapShader(planche, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
}

@Composable
fun rememberSalle(): Salle {
    val contexte = LocalContext.current
    return remember { Salle(contexte) }
}

/** L'hémicycle coloré selon le vote. Toucher un siège nomme son occupant. */
@Composable
fun Hemicycle(deputes: List<VoteDepute>, groupes: Map<String, GroupeEntite>, onDepute: (String) -> Unit) {
    val salle = rememberSalle()
    val occupes = remember(deputes) { deputes.filter { it.siege != null && salle.maquette.connait(it.siege) }.associateBy { it.siege!! } }
    var choisi by rememberSaveable(deputes) { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fauteuils(
            salle, "Hémicycle : chaque siège a la couleur du vote de son député.", occupes.keys, choisi, { choisi = it },
        ) { couleurSiege(Choix.deCode(occupes[it]?.vote)) }
        Legende()
        val depute = choisi?.let(occupes::get)
        if (depute == null) Consigne("Touchez un siège pour savoir qui l’occupe.")
        else LigneDepute(depute, groupes[depute.groupe]?.sigle) { onDepute(depute.id) }
    }
}

/** Les places des membres d'un parti, à sa couleur. Toucher un siège nomme son occupant. */
@Composable
fun HemicycleParti(salle: Salle, membres: List<Depute>, groupe: GroupeEntite?, onDepute: (String) -> Unit) {
    val occupes = remember(membres) { membres.filter { it.siege != null && salle.maquette.connait(it.siege) }.associateBy { it.siege!! } }
    var choisi by rememberSaveable(groupe?.organeRef) { mutableStateOf<Int?>(null) }
    val couleur = couleurGroupe(groupe?.couleur, clair = false).toArgb()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fauteuils(
            salle, "Hémicycle : les sièges des députés du parti sont à sa couleur.", occupes.keys, choisi, { choisi = it },
        ) { if (it in occupes) couleur else AUTRE_SIEGE }
        val depute = choisi?.let(occupes::get)
        if (depute == null) Consigne("Touchez un siège en couleur pour savoir qui l’occupe.")
        else EnteteLien(depute.nom) { onDepute(depute.id) }
    }
}

/** La place d'un député, à la couleur de son parti et entourée. */
@Composable
fun HemicycleDepute(salle: Salle, siege: Int, groupe: GroupeEntite?) {
    if (!salle.maquette.connait(siege)) return
    val couleur = couleurGroupe(groupe?.couleur, clair = false).toArgb()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Fauteuils(salle, "Hémicycle : le siège n° $siege, celui du député, est entouré.", emptySet(), siege, {}) {
            if (it == siege) couleur else AUTRE_SIEGE
        }
        Consigne("Siège n°\u00A0$siege, entouré en blanc.")
    }
}

@Composable
private fun Consigne(texte: String) = Text(
    if (EN_VOLUME) "$texte Glissez pour tourner, écartez deux doigts pour agrandir." else texte,
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * La salle des séances, un fauteuil par siège. Vue de trois quarts au départ ; un doigt l'incline et la fait tourner,
 * deux doigts l'agrandissent. La salle reste de nuit, même en mode clair. Seuls les sièges `touchables` répondent ; `choisi` est entouré.
 */
@Composable
private fun Fauteuils(
    salle: Salle, description: String, touchables: Set<Int>, choisi: Int?, onChoisir: (Int?) -> Unit, couleur: (Int) -> Int,
) {
    val maquette = salle.maquette
    var vue by rememberSaveable(stateSaver = SAUVEGARDE_VUE) { mutableStateOf(if (EN_VOLUME) Vue.TROIS_QUARTS else Vue.DESSUS) }
    val marque = COULEURS_SOMBRES.onSurface
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1.45f).clipToBounds()
            .then(if (modeClair) Modifier.background(COULEURS_SOMBRES.background, FORME) else Modifier)
            .semantics { contentDescription = description }
            .pointerInput(touchables) {
                detectTapGestures { onChoisir(maquette.siegeProche(it, 16.dp.toPx(), touchables)) }
            }
            .then(
                if (EN_VOLUME) Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var parcouru = Offset.Zero
                        var enCours = false
                        do {
                            val evenement = awaitPointerEvent()
                            val doigts = evenement.changes.count { it.pressed && it.previousPressed }
                            val trajet = evenement.calculatePan()
                            parcouru += trajet
                            // En deçà, c'est un toucher : il désigne un siège.
                            enCours = enCours || doigts > 1 || parcouru.getDistance() > viewConfiguration.touchSlop
                            if (enCours) {
                                vue = if (doigts > 1) vue.pincer(
                                    evenement.calculateZoom(), evenement.calculateCentroid(), trajet, size.width.toFloat(), size.height.toFloat(),
                                ) else vue.glisser(trajet / density)
                                evenement.changes.forEach { it.consume() }
                            }
                        } while (evenement.changes.any { it.pressed })
                        vue = vue.relacher()
                    }
                } else Modifier,
            ),
    ) {
        maquette.projeter(vue, size.width, size.height, couleur)
        if (EN_VOLUME) drawIntoCanvas {
            it.nativeCanvas.drawVertices(
                VertexMode.TRIANGLES, maquette.nombre, maquette.points, 0, maquette.images, 0, maquette.teintes, 0, null, 0, 0, salle.pinceau,
            )
        } else for (numero in maquette.sieges) drawCircle(Color(couleur(numero)), 2.6.dp.toPx(), maquette.ecran(numero))
        choisi?.let { drawCircle(marque, 9.dp.toPx(), maquette.ecran(it), style = Stroke(2.dp.toPx())) }
    }
}

/** Velours des fauteuils dont le député n'a pas voté, ou vides : sombre, pour ne pas passer pour un « contre ». */
private const val VELOURS = 0xFF6E1226.toInt()

/** Fauteuils des autres, sur la page d'un parti ou d'un député : un gris sombre, loin de toutes les couleurs de parti. */
private const val AUTRE_SIEGE = 0xFF343A45.toInt()

fun couleurSiege(choix: Choix?): Int = choix?.let { couleurChoix(it, clair = false).toArgb() } ?: VELOURS

/** Avant Android 10, le téléphone ne sait pas dessiner ces volumes : l'hémicycle reste vu de dessus. */
private val EN_VOLUME = Build.VERSION.SDK_INT >= 29

private val SAUVEGARDE_VUE = listSaver<Vue, Float>({ listOf(it.lacet, it.inclinaison, it.zoom, it.dx, it.dy) }, { Vue(it[0], it[1], it[2], it[3], it[4]) })

/** Député à la couleur de son vote. */
@Composable
fun LigneDepute(depute: VoteDepute, sigle: String?, onClic: () -> Unit) {
    val choix = Choix.deCode(depute.vote)
    Row(
        Modifier.fillMaxWidth().panneau(couleurChoix(choix)).heightIn(min = 48.dp).clickable(enabled = depute.nom != null, onClick = onClic)
            .semantics(mergeDescendants = true) { stateDescription = choix?.libelle ?: "Non-votant" }
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(depute.nom ?: "Ancien député", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        val note = listOfNotNull("Non-votant".takeIf { choix == null }, "par délégation".takeIf { depute.delegation }, sigle)
        Text(note.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
