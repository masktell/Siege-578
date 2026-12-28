package fr.siege578.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.Choix
import fr.siege578.donnees.DEBAT_JSON
import fr.siege578.donnees.Dossier
import fr.siege578.donnees.ErreurPcloud
import fr.siege578.donnees.F_DEBAT
import fr.siege578.donnees.F_TEXTE
import fr.siege578.donnees.GROUPES_JSON
import fr.siege578.donnees.INDEX_JSON
import fr.siege578.donnees.Raison
import fr.siege578.donnees.TEXTE_JSON
import fr.siege578.donnees.scrutinJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp")
class VotesViewModelTest {
    @get:Rule
    val page = createComposeRule()

    private lateinit var base: Base
    private var panne = false
    private var index = INDEX_JSON
    private val fichiers get() = listOf(
        "index-20261223T080000Z.json" to index,
        "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        "VTANR5L17V10446-a1b2c3d4e5f6.json" to scrutinJson("VTANR5L17V10446"),
        "VTANR5L17V10331-0123456789ab.json" to scrutinJson("VTANR5L17V10331", "2026-12-03", "L2"),
        F_TEXTE to TEXTE_JSON,
        F_DEBAT to DEBAT_JSON,
    )
    private val dossier = object : Dossier {
        override fun lister(): Map<String, Long> {
            if (panne) throw ErreurPcloud("Pas de connexion.", Raison.RESEAU)
            return fichiers.withIndex().associate { (i, f) -> f.first to i.toLong() }
        }

        override fun telecharger(fileid: Long) = fichiers[fileid.toInt()].second.toByteArray()
    }

    @Before
    fun ouvrir() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        base = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Base::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun fermer() {
        // Une lecture encore en cours sur une base fermée ferait échouer le test suivant.
        runBlocking { withTimeout(10_000) { modeles.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } } }
        base.close()
        Dispatchers.resetMain()
    }

    private val jours = setOf("2026-12-15", "2026-12-03")

    /** Une application où les deux votes ont été importés. */
    private fun rempli() = modele().also { m ->
        m.attendre { it.attente != null && !it.enCours }
        m.importerJours(jours)
        m.attendre { it.lois.size == 2 && !it.enCours }
    }

    private val modeles = mutableListOf<VotesViewModel>()
    private fun modele() = VotesViewModel(base.votes(), Actualisation(base.votes()), { dossier }).also(modeles::add)

    private fun VotesViewModel.attendre(condition: (EtatApp) -> Boolean): EtatApp =
        runBlocking { withTimeout(10_000) { etat.first(condition) } }

    @Test
    fun `a l'ouverture les votes sont seulement comptes`() {
        val etat = modele().attendre { it.charge && it.attente != null && !it.enCours }
        assertEquals(mapOf("2026-12-15" to 1, "2026-12-03" to 1), etat.attente)
        assertTrue(etat.lois.isEmpty() && etat.message == null)
    }

    @Test
    fun `sans credits, l'accueil le dit jusqu'a la recharge`() {
        index = INDEX_JSON.replaceFirst("{", """{"alerte": {"type": "credits", "depuis": "2026-12-20"},""")
        val modele = modele()
        modele.attendre { it.charge && it.alerte?.depuis == "2026-12-20" && !it.enCours }
        page.setContent { Application(modele) }
        page.onNodeWithText("Le robot n’a plus de crédits depuis le 20/12/26").assertExists()
        index = INDEX_JSON
        modele.chercher()
        modele.attendre { it.charge && it.alerte == null && !it.enCours }
        page.onNodeWithText("Le robot n’a plus de crédits depuis le 20/12/26").assertDoesNotExist()
    }

    @Test
    fun `limite du jour atteinte, l'accueil le dit avec la date de reprise`() {
        index = INDEX_JSON.replaceFirst("{", """{"alerte": {"type": "plafond_jour", "depuis": "2026-12-20"},""")
        val modele = modele()
        modele.attendre { it.charge && it.alerte != null && !it.enCours }
        page.setContent { Application(modele) }
        page.onNodeWithText("Limite de dépenses du jour atteinte le 20/12/26").assertExists()
        page.onNodeWithText("Les nouvelles lois sont en attente. Elles arriveront à partir du 21/12/26.").assertExists()
    }

    @Test
    fun `limite du mois atteinte, l'accueil le dit avec la date de reprise`() {
        index = INDEX_JSON.replaceFirst("{", """{"alerte": {"type": "plafond", "depuis": "2026-12-20"},""")
        val modele = modele()
        modele.attendre { it.charge && it.alerte != null && !it.enCours }
        page.setContent { Application(modele) }
        page.onNodeWithText("Limite de dépenses du mois atteinte le 20/12/26").assertExists()
        page.onNodeWithText("Les nouvelles lois sont en attente. Elles arriveront à partir du 01/01/27.").assertExists()
    }

    @Test
    fun `les jours choisis sont importes, et un vote compte`() {
        val modele = modele()
        modele.attendre { it.attente != null && !it.enCours }
        modele.importerJours(setOf("2026-12-03"))
        val premier = modele.attendre { it.lois.size == 1 && !it.enCours }
        assertEquals(mapOf("2026-12-15" to 1), premier.attente)
        assertEquals("1 loi ajoutée.", premier.message!!.texte)
        modele.importerJours(jours)
        val etat = modele.attendre { it.lois.size == 2 && !it.enCours }
        assertEquals(listOf("Le logement", "Les forêts"), etat.lois.map { it.titre })
        modele.voter("VTANR5L17V10446", Choix.POUR)
        val apres = modele.attendre { it.votes.isNotEmpty() && it.accords.isNotEmpty() }
        assertEquals("PO1", apres.accords.first().organeRef)
        assertEquals(100, apres.accords.first().taux)
    }

    @Test
    fun `un vote annule redevient a voter`() {
        val modele = rempli()
        modele.voter("VTANR5L17V10446", Choix.POUR)
        modele.attendre { it.votes.isNotEmpty() }
        modele.annulerVote("VTANR5L17V10446")
        val etat = modele.attendre { it.votes.isEmpty() && it.accords.isEmpty() }
        assertEquals(2, etat.scrutins.size)
    }

    @Test
    fun `voter, changer d'avis et annuler n'affichent aucun message`() {
        val modele = rempli()
        val uid = "VTANR5L17V10446"
        modele.effacerMessage() // celui de l'importation
        modele.voter(uid, Choix.POUR)
        assertNull(modele.attendre { it.votes[uid] == Choix.POUR }.message)
        modele.voter(uid, Choix.CONTRE)
        assertNull(modele.attendre { it.votes[uid] == Choix.CONTRE }.message)
        modele.annulerVote(uid)
        assertNull(modele.attendre { it.votes.isEmpty() }.message)
    }

    @Test
    fun `le tutoriel s'ouvre d'abord, puis se relance depuis les parametres`() {
        var fins = 0
        val modele = modele()
        modele.attendre { it.attente != null && !it.enCours }
        page.setContent { Application(modele, tutorielDabord = true, onTutorielFini = { fins++ }) }
        page.onNodeWithText("Passer").performClick()
        page.onNodeWithText("Passer").assertDoesNotExist()
        assertEquals(1, fins)
        page.onNodeWithContentDescription("Menu").performClick()
        page.onNodeWithText("Paramètres").performClick()
        page.onNodeWithText("Revoir le tutoriel").performClick()
        page.onNodeWithText("Bienvenue dans Siège 578").assertExists()
        page.onNodeWithText("Passer").performClick()
        page.onNodeWithText("Revoir le tutoriel").assertExists() // de retour dans les paramètres
    }

    @Test
    fun `la loi suivante n'est proposee que depuis a voter`() {
        val modele = rempli()
        page.setContent { Application(modele) }
        fun toucher(texte: String) {
            page.waitUntil(10_000) { page.onAllNodesWithText(texte).fetchSemanticsNodes().isNotEmpty() }
            page.onAllNodesWithText(texte).onFirst().performClick()
            page.waitForIdle()
        }
        toucher("Titre simple VTANR5L17V10446")
        toucher("Pour")
        page.waitUntil(10_000) { page.onAllNodesWithText("Votre vote : pour").fetchSemanticsNodes().isNotEmpty() }
        page.onNodeWithText("Loi suivante").assertExists()
        toucher("‹ Retour")
        toucher("Mes votes")
        toucher("Titre simple VTANR5L17V10446")
        page.onNodeWithText("Votre vote : pour").assertExists()
        page.onNodeWithText("Loi suivante").assertDoesNotExist()
        toucher("‹ Retour")
        toucher("À voter")
        toucher("Titre simple VTANR5L17V10331")
        toucher("Contre")
        toucher("Voir mon bilan") // plus aucune loi à voter
        page.onNodeWithText("‹ Retour").assertDoesNotExist()
    }

    @Test
    fun `texte et debats se lisent en ligne, puis restent en memoire`() = runBlocking {
        val modele = rempli()
        val uid = "VTANR5L17V10446"
        assertEquals("proposition de loi sur les villages", (modele.texte(uid) as Lecture.Pret).contenu.titre)
        assertEquals("2026-12-01", (modele.debat(uid, 0) as Lecture.Pret).contenu.date)
        assertTrue(modele.debat(uid, 1) is Lecture.Echec) // annoncé, mais absent du dossier
        assertTrue(modele.debat(uid, 9) is Lecture.Echec)
        panne = true
        assertTrue(modele.texte(uid) is Lecture.Pret && modele.debat(uid, 0) is Lecture.Pret)
        assertEquals("Pas de connexion.", (modele.debat(uid, 1) as Lecture.Echec).raison)
    }

    @Test
    fun `sans reseau a la premiere ouverture, l'erreur est dite puis actualiser suffit`() {
        panne = true
        val modele = modele()
        assertEquals("Pas de connexion.", modele.attendre { it.message != null && !it.enCours }.message!!.texte)
        panne = false
        modele.chercher()
        assertEquals(2, modele.attendre { it.attente != null && !it.enCours }.attente!!.size)
    }

    @Test
    fun `a l'ouverture l'application s'actualise, et hors ligne garde ses donnees`() {
        rempli()
        panne = true
        val etat = modele().attendre { it.message != null && it.charge && !it.enCours && it.lois.isNotEmpty() }
        assertTrue(etat.message!!.erreur)
        assertEquals(2, etat.lois.size)
    }

    @Test
    fun `les votes s'exportent et se reimportent, un fichier etranger ne change rien`() {
        val modele = modele()
        modele.voter("VTANR5L17V10446", Choix.CONTRE)
        modele.attendre { it.votes.isNotEmpty() }
        val export = runBlocking { modele.exporterVotes() }
        assertTrue("pcloud" !in export)
        modele.voter("VTANR5L17V10446", Choix.POUR)
        modele.attendre { it.votes.values.single() == Choix.POUR }
        modele.importerVotes("n'importe quoi")
        assertTrue(modele.attendre { it.message?.erreur == true }.message!!.erreur)
        assertEquals(Choix.POUR, modele.etat.value.votes.values.single())
        modele.importerVotes(export)
        modele.attendre { it.votes.values.single() == Choix.CONTRE }
    }
}
