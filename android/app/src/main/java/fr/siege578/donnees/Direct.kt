package fr.siege578.donnees

import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import org.xml.sax.SAXException

private const val SITE = "https://videos.assemblee-nationale.fr"

/** Une ligne par retransmission en cours : son numéro de caméra, puis celui de la vidéo. Vide : aucun direct. */
const val EN_COURS = "$SITE/live/live.txt"
const val PROGRAMME = "$SITE/php/getedito.php"
const val PROCHAINES_SEANCES = "https://www.assemblee-nationale.fr/dyn/seance-publique"

const val FLUX_HEMICYCLE = 36
private val PARIS: ZoneId = ZoneId.of("Europe/Paris")

/** Le site annonce une réunion un peu avant l'heure ; une séance, elle, commence parfois en retard. */
private const val AVANCE = 10
private const val RETARD = 15
private const val UN_JOUR = 24 * 60
private const val PETIT_MATIN = 6 * 60
private const val VALIDITE_PROCHAINES = 30 * 60_000L

/**
 * Une séance ou une réunion filmée. `minute` : l'heure prévue, comptée depuis minuit ; nulle si elle n'est pas annoncée.
 * `date` : le jour prévu, qui reste celui de la veille pour une séance de nuit.
 */
data class Diffusion(
    val flux: Int, val nom: String, val minute: Int?, val titre: String?, val sujets: List<String>, val date: LocalDate? = null,
) {
    val hemicycle: Boolean get() = flux == FLUX_HEMICYCLE
    val video: String get() = "$SITE/live/live$flux/playlist$flux.m3u8"
    val heure: String? get() = minute?.let { "%d h %02d".format(it / 60 % 24, it % 60) }
}

/** Une séance publique des prochains jours. */
data class Seance(val date: LocalDate, val heure: LocalTime, val sujets: List<String>)

/** `prochaines` : les séances du premier jour à venir, quand rien n'est prévu aujourd'hui dans l'hémicycle. */
data class Direct(val enCours: List<Diffusion>, val aVenir: List<Diffusion>, val prochaines: List<Seance> = emptyList())

internal class Programme(val jour: Int?, val diffusions: List<Diffusion>)

/** Numéros des caméras qui diffusent en ce moment. */
internal fun lireEnCours(texte: String): Set<Int> =
    texte.lines().mapNotNull { it.trim().substringBefore(' ').toIntOrNull() }.filter { it in 1..99 }.toSet()

private val JOUR = Regex("""\b(\d{1,2})(?:er)?\s+\p{L}+\s+\d{4}\b""")

/** Le programme du jour. Les réunions sans numéro de caméra ne sont pas filmées, ou répètent une autre ligne. */
internal fun lireProgramme(xml: String): Programme {
    if ("<!DOCTYPE" in xml) throw SAXException("document inattendu")
    val racine = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.trimStart('\uFEFF').byteInputStream()).documentElement
    val diffusions = racine.enfants("diffusion").mapNotNull { d ->
        val flux = d.texte("flux").toIntOrNull() ?: return@mapNotNull null
        val heure = d.texte("heure").toIntOrNull()?.takeIf { it / 100 in 0..23 && it % 100 in 0..59 }
        val nom = if (flux == FLUX_HEMICYCLE) "Séance dans l’hémicycle" else d.texte("libelle").ifEmpty { "Retransmission" }
        Diffusion(flux, nom, heure?.let { it / 100 * 60 + it % 100 }, d.texte("titre").ifEmpty { null }, lireSujets(d.texte("sujet")))
    }
    return Programme(JOUR.find(racine.texte("titre"))?.groupValues?.get(1)?.toInt(), diffusions)
}

private fun Element.enfants(nom: String): List<Element> =
    (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>().filter { it.tagName == nom }

private fun Element.texte(nom: String) = enfants(nom).firstOrNull()?.textContent.orEmpty().trim()

private val COUPURE = Regex("""<br\s*/?>|[\r\n]+""")
private val BALISE = Regex("<[^>]*>")
private val HORAIRE = Regex("""\d{1,2}\s?h\s?\d{0,2}\s*:?""")

/** Les points de l'ordre du jour, sans leur tiret ni leur point-virgule. */
private fun lireSujets(texte: String): List<String> = texte.split(COUPURE)
    .map { ligne ->
        BALISE.replace(ligne, "").replace("&nbsp;", " ").replace('\u00A0', ' ')
            .trimStart { !it.isLetterOrDigit() && it != '«' && it != '(' }.trimEnd { it.isWhitespace() || it == ';' }
    }
    .filter { it.isNotEmpty() && !HORAIRE.matches(it) }

/** Ce qui est filmé maintenant, l'hémicycle d'abord, puis ce qui est annoncé pour plus tard dans la journée. */
internal fun assembler(enCours: Set<Int>, programme: Programme, maintenant: LocalDateTime): Direct {
    val minute = maintenant.hour * 60 + maintenant.minute
    val duJour = programme.jour == null || programme.jour == maintenant.dayOfMonth
    // Une séance de nuit finit après minuit : son programme est encore celui de la veille.
    val veille = programme.jour == maintenant.minusDays(1).dayOfMonth && minute < PETIT_MATIN
    val date = maintenant.toLocalDate().minusDays(if (veille && !duJour) 1 else 0)
    val diffusions = if (duJour || veille) programme.diffusions.map { it.copy(date = date) } else emptyList()
    val heure = if (veille && !duJour) minute + UN_JOUR else minute
    val directs = enCours.map { flux ->
        diffusions.filter { it.flux == flux && it.minute != null && it.minute <= heure + AVANCE }.maxByOrNull { it.minute!! }
            ?: Diffusion(flux, if (flux == FLUX_HEMICYCLE) "Séance dans l’hémicycle" else "Réunion filmée", null, null, emptyList())
    }
    val ordre = compareByDescending<Diffusion> { it.hemicycle }.thenBy { it.minute ?: 0 }.thenBy { it.flux }
    val aVenir = diffusions.filter { d ->
        d.minute != null && d !in directs && d.minute > if (d.flux in enCours) heure else heure - RETARD
    }
    return Direct(directs.sortedWith(ordre), aVenir.sortedWith(compareBy<Diffusion> { it.minute }.thenByDescending { it.hemicycle }))
}

private val HEURE_SEANCE = Regex("""<b>\s*(\d{1,2})h(\d{2})\s*</b>""")
private val DATE_SEANCE = Regex("""/ics/(\d{4}-\d{2}-\d{2})/""")
private val POINT = Regex("""<li class="point-odj">(.*?)</li>""", RegexOption.DOT_MATCHES_ALL)
private val ENTITE = Regex("""&(?:#(\d{1,6})|(amp|quot|lt|gt));""")

/** Les séances annoncées sur la page de l'ordre du jour, dans l'ordre. */
internal fun lireSeances(html: String): List<Seance> = html.split("data-reunion-id=").drop(1).mapNotNull { morceau ->
    val heure = HEURE_SEANCE.find(morceau)?.destructured ?: return@mapNotNull null
    val date = DATE_SEANCE.find(morceau)?.groupValues?.get(1) ?: return@mapNotNull null
    val sujets = POINT.findAll(morceau).flatMap { lireSujets(sansEntites(it.groupValues[1])) }.toList()
    runCatching { Seance(LocalDate.parse(date), LocalTime.of(heure.component1().toInt(), heure.component2().toInt()), sujets) }.getOrNull()
}.distinct().sortedWith(compareBy({ it.date }, { it.heure }))

private fun sansEntites(texte: String) = ENTITE.replace(texte) { m ->
    m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: mapOf("amp" to "&", "quot" to "\"", "lt" to "<", "gt" to ">").getValue(m.groupValues[2])
}

/** Ce que l'Assemblée filme et annonce, lu sur son site. */
class DirectAssemblee(
    private val http: Http = HttpReel,
    private val horloge: Clock = Clock.system(PARIS),
    private val fil: CoroutineDispatcher = Dispatchers.IO,
) {
    private var seances: List<Seance> = emptyList()
    private var seancesLues = 0L

    /** `IOException` si le site ne répond pas. Un programme ou un ordre du jour illisible manque sans gêner le direct. */
    suspend fun lire(): Direct = withContext(fil) {
        val enCours = lireEnCours(http.lire(EN_COURS).decodeToString())
        val programme = facultatif { lireProgramme(http.lire(PROGRAMME).decodeToString()) } ?: Programme(null, emptyList())
        val maintenant = LocalDateTime.now(horloge.withZone(PARIS))
        val direct = assembler(enCours, programme, maintenant)
        if ((direct.enCours + direct.aVenir).any { it.hemicycle }) direct else direct.copy(prochaines = prochaines(maintenant))
    }

    private fun prochaines(maintenant: LocalDateTime): List<Seance> {
        if (seances.isEmpty() || horloge.millis() - seancesLues > VALIDITE_PROCHAINES) {
            facultatif { lireSeances(http.lire(PROCHAINES_SEANCES).decodeToString()) }?.let {
                seances = it
                seancesLues = horloge.millis()
            }
        }
        val futures = seances.filter { it.date.atTime(it.heure) > maintenant }
        return futures.filter { it.date == futures.first().date }
    }

    private fun <T> facultatif(lire: () -> T): T? = try {
        lire()
    } catch (_: IOException) {
        null
    } catch (_: SAXException) {
        null
    }
}
