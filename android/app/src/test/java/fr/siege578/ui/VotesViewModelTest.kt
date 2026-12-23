package fr.siege578.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.Choix
import fr.siege578.donnees.Dossier
import fr.siege578.donnees.ErreurPcloud
import fr.siege578.donnees.GROUPES_JSON
import fr.siege578.donnees.INDEX_JSON
import fr.siege578.donnees.Raison
import fr.siege578.donnees.Reglages
import fr.siege578.donnees.scrutinJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val LIEN = "https://e.pcloud.link/publink/show?code=kZabc"

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VotesViewModelTest {
    private lateinit var base: Base
    private val reglages = object : Reglages { override var lien: String? = null }
    private var panne = false
    private val fichiers = listOf(
        "index-20261223T080000Z.json" to INDEX_JSON,
        "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        "VTANR5L17V10446-a1b2c3d4e5f6.json" to scrutinJson("VTANR5L17V10446"),
        "VTANR5L17V10331-0123456789ab.json" to scrutinJson("VTANR5L17V10331", "2026-12-03", "L2"),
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
        base.close()
        Dispatchers.resetMain()
    }

    private fun modele() = VotesViewModel(base.votes(), reglages, Actualisation(base.votes()), { dossier })

    private fun VotesViewModel.attendre(condition: (EtatApp) -> Boolean): EtatApp =
        runBlocking { withTimeout(10_000) { etat.first(condition) } }

    @Test
    fun `un bon lien est enregistre puis les fiches arrivent, et un vote compte`() {
        val modele = modele()
        assertEquals(false, modele.attendre { it.charge }.lienPresent)
        modele.enregistrerLien("  $LIEN ")
        val etat = modele.attendre { it.lois.size == 2 && !it.enCours }
        assertEquals(LIEN, reglages.lien)
        assertEquals(listOf("Le logement", "Les forêts"), etat.lois.map { it.titre })
        modele.voter("VTANR5L17V10446", Choix.POUR)
        val apres = modele.attendre { it.votes.isNotEmpty() && it.accords.isNotEmpty() }
        assertEquals("PO1", apres.accords.first().organeRef)
        assertEquals(100, apres.accords.first().taux)
    }

    @Test
    fun `un vote annule redevient a voter`() {
        val modele = modele()
        modele.enregistrerLien(LIEN)
        modele.attendre { it.lois.size == 2 && !it.enCours }
        modele.voter("VTANR5L17V10446", Choix.POUR)
        modele.attendre { it.votes.isNotEmpty() }
        modele.annulerVote("VTANR5L17V10446")
        val etat = modele.attendre { it.votes.isEmpty() && it.accords.isEmpty() }
        assertEquals(2, etat.scrutins.size)
    }

    @Test
    fun `un mauvais lien ou un dossier en panne n'est pas enregistre`() {
        val modele = modele()
        modele.enregistrerLien("bonjour")
        assertTrue(modele.attendre { it.message != null }.message!!.erreur)
        modele.effacerMessage()
        panne = true
        modele.enregistrerLien(LIEN)
        assertEquals("Pas de connexion.", modele.attendre { it.message != null && !it.enCours }.message!!.texte)
        assertNull(reglages.lien)
    }

    @Test
    fun `a l'ouverture l'application s'actualise, et hors ligne garde ses donnees`() {
        reglages.lien = LIEN
        modele().attendre { it.lois.size == 2 && !it.enCours }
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
        assertTrue(modele.attendre { it.message != null }.message!!.erreur)
        assertEquals(Choix.POUR, modele.etat.value.votes.values.single())
        modele.importerVotes(export)
        modele.attendre { it.votes.values.single() == Choix.CONTRE }
    }
}
