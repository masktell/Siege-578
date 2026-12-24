package fr.siege578.donnees

import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

private fun ligne(flux: String, heure: String, libelle: String, sujet: String, titre: String = "") =
    "<diffusion><libelle>$libelle</libelle><heure>$heure</heure><flux>$flux</flux><sujet>$sujet</sujet><titre>$titre</titre></diffusion>"

private val JOURNEE = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<editorial><titre>Mercredi 16 décembre 2026</titre>" +
    ligne("31", "0900", "Commission des affaires culturelles", "09h00 :&lt;br&gt;- Table ronde ;&lt;br&gt;•\tExamen d’un texte.&lt;br&gt;", "Table ronde") +
    ligne("", "0900", "Commission des affaires étrangères", "Non filmée") +
    ligne("36", "0900", "ASSEMBLEE NATIONALE", "- Motions de censure", "1ère séance") +
    ligne("36", "1400", "ASSEMBLEE NATIONALE", "- Logement") +
    ligne("36", "2130", "ASSEMBLEE NATIONALE", "- Suite du logement") + "</editorial>"

private const val ORDRE_DU_JOUR = """<div data-reunion-id="R1"><b>15h00</b> - <a href="https://x/agendas/ics/2027-01-05/reunion/A"></a>
<ul><li class="point-odj">Questions au Gouvernement</li><li class="point-odj">Débat sur l&#039;école </li></ul></div>
<div data-reunion-id="R2"><b>21h30</b> - <a href="https://x/agendas/ics/2027-01-05/reunion/B"></a></div>
<div data-reunion-id="R3"><b>9h00</b> - <a href="https://x/agendas/ics/2027-01-06/reunion/C"></a></div>"""

class DirectTest {
    private fun a(jour: Int, heure: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, jour, heure, minute)
    private fun direct(flux: Set<Int>, quand: LocalDateTime) = assembler(flux, lireProgramme(JOURNEE), quand)

    @Test
    fun `chaque ligne du site est une camera qui diffuse`() {
        assertEquals(setOf(31, 36), lireEnCours("31 19871659_6b1fae62153e2\r\n36 19871393_6b1f9e80034ad\n"))
        assertEquals(emptySet<Int>(), lireEnCours(""))
        assertEquals(emptySet<Int>(), lireEnCours("<html>erreur</html>"))
    }

    @Test
    fun `le programme garde les reunions filmees et des sujets propres`() {
        val programme = lireProgramme(JOURNEE)
        assertEquals(16, programme.jour)
        assertEquals(listOf(31, 36, 36, 36), programme.diffusions.map { it.flux })
        assertEquals(listOf("Table ronde", "Examen d’un texte."), programme.diffusions[0].sujets)
        assertEquals("9 h 00", programme.diffusions[0].heure)
        assertEquals("https://videos.assemblee-nationale.fr/live/live36/playlist36.m3u8", programme.diffusions[1].video)
    }

    @Test
    fun `l'hemicycle d'abord, avec la seance de l'heure, puis la suite de la journee`() {
        val matin = direct(setOf(31, 36), a(16, 10))
        assertEquals(listOf("1ère séance", "Table ronde"), matin.enCours.map { it.titre })
        assertEquals(listOf("14 h 00", "21 h 30"), matin.aVenir.map { it.heure })
        assertEquals(listOf("Logement"), direct(setOf(36), a(16, 13, 55)).enCours[0].sujets)
    }

    @Test
    fun `une seance en retard reste annoncee`() {
        assertEquals(listOf("14 h 00", "21 h 30"), direct(emptySet(), a(16, 14, 10)).aVenir.map { it.heure })
        assertEquals(listOf("21 h 30"), direct(emptySet(), a(16, 15)).aVenir.map { it.heure })
    }

    @Test
    fun `apres minuit, la seance de nuit garde son programme`() {
        assertEquals(listOf("Suite du logement"), direct(setOf(36), a(17, 0, 30)).enCours[0].sujets)
        assertEquals(emptyList<Diffusion>(), direct(setOf(36), a(17, 0, 30)).aVenir)
        assertEquals(LocalDate.of(2026, 12, 16), direct(setOf(36), a(17, 0, 30)).enCours[0].date)
        assertEquals(LocalDate.of(2026, 12, 16), direct(setOf(36), a(16, 22)).enCours[0].date)
    }

    @Test
    fun `un programme d'un autre jour est ignore, le direct reste`() {
        val d = direct(setOf(36, 40), a(18, 10))
        assertEquals(listOf(36, 40), d.enCours.map { it.flux })
        assertEquals(listOf(null, null), d.enCours.map { it.titre })
        assertEquals(emptyList<Diffusion>(), d.aVenir)
    }

    private fun assemblee(vararg pages: Pair<String, String>) = DirectAssemblee(
        { url -> pages.toMap()[url]?.toByteArray() ?: throw IOException("panne") },
        Clock.fixed(Instant.parse("2026-12-24T12:00:00Z"), ZoneOffset.UTC), Dispatchers.Unconfined,
    )

    @Test
    fun `sans seance aujourd'hui, celles du prochain jour s'affichent`() = runBlocking {
        val d = assemblee(EN_COURS to "", PROGRAMME to "<editorial><titre>Aucune séance</titre></editorial>", PROCHAINES_SEANCES to ORDRE_DU_JOUR).lire()
        val jour = LocalDate.of(2027, 1, 5)
        assertEquals(
            listOf(Seance(jour, LocalTime.of(15, 0), listOf("Questions au Gouvernement", "Débat sur l'école")), Seance(jour, LocalTime.of(21, 30), emptyList())),
            d.prochaines,
        )
    }

    @Test
    fun `un programme illisible ne cache pas le direct, un site muet est une panne`() {
        val d = runBlocking { assemblee(EN_COURS to "36 1_a", PROGRAMME to "pas du XML").lire() }
        assertEquals(listOf(36), d.enCours.map { it.flux })
        assertThrows(IOException::class.java) { runBlocking { assemblee().lire() } }
    }
}
